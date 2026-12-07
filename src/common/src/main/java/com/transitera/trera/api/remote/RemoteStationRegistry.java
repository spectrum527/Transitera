package com.transitera.trera.api.remote;

import com.transitera.trera.core.BlockPos3i;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry resolving face-adjacent blocks around Communication Base Stations into
 * {@link RemoteStationTarget} instances via direct interface implementation, explicit coordinate
 * registrations, or priority-ordered {@link RemoteStationAdapter}s.
 */
public final class RemoteStationRegistry {

    private record StationKey(String dimensionId, BlockPos3i pos) {
    }

    private static final Comparator<RemoteStationAdapter> ADAPTER_ORDER = Comparator
            .comparingInt(RemoteStationAdapter::priority)
            .thenComparing(a -> normalizeId(a.adapterId()));

    private static final RemoteStationRegistry GLOBAL = new RemoteStationRegistry();

    /** @return shared global {@link RemoteStationRegistry} instance */
    public static RemoteStationRegistry global() {
        return GLOBAL;
    }

    private final List<RemoteStationAdapter> adapters = new ArrayList<>();
    private final Map<StationKey, RemoteStationTarget> directTargets = new ConcurrentHashMap<>();

    /** Creates an isolated remote station registry. */
    public RemoteStationRegistry() {
    }

    /**
     * Registers or replaces a {@link RemoteStationAdapter} keyed by its normalized {@code adapterId}.
     *
     * @param adapter adapter to register
     */
    public synchronized void registerAdapter(RemoteStationAdapter adapter) {
        Objects.requireNonNull(adapter, "adapter");
        String normId = normalizeId(adapter.adapterId());
        if (normId.isEmpty()) {
            throw new IllegalArgumentException("RemoteStationAdapter.adapterId() must not be blank");
        }
        adapters.removeIf(existing -> normalizeId(existing.adapterId()).equals(normId));
        adapters.add(adapter);
        adapters.sort(ADAPTER_ORDER);
    }

    /** Removes a {@link RemoteStationAdapter} by ID. */
    public synchronized boolean unregisterAdapter(String adapterId) {
        String normId = normalizeId(adapterId);
        if (normId.isEmpty()) {
            return false;
        }
        return adapters.removeIf(existing -> normalizeId(existing.adapterId()).equals(normId));
    }

    /** Returns an unmodifiable snapshot of all registered adapters in priority order. */
    public synchronized List<RemoteStationAdapter> allAdapters() {
        return Collections.unmodifiableList(new ArrayList<>(adapters));
    }

    /** Registers a direct {@link RemoteStationTarget} at {@code (dimensionId, pos)}. */
    public void registerDirectTarget(String dimensionId, BlockPos3i pos, RemoteStationTarget target) {
        Objects.requireNonNull(dimensionId, "dimensionId");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(target, "target");
        String normDim = dimensionId.trim();
        if (normDim.isEmpty()) {
            throw new IllegalArgumentException("dimensionId must not be blank");
        }
        directTargets.put(new StationKey(normDim, pos), target);
    }

    /** Unregisters a direct {@link RemoteStationTarget} at {@code (dimensionId, pos)}. */
    public boolean unregisterDirectTarget(String dimensionId, BlockPos3i pos) {
        if (dimensionId == null || pos == null) {
            return false;
        }
        return directTargets.remove(new StationKey(dimensionId.trim(), pos)) != null;
    }

    /**
     * Resolves a {@link RemoteStationTarget} for an adjacent block/host object using the precedence:
     * <ol>
     *   <li>If {@code hostObject} directly implements {@link RemoteStationTarget}, returns it immediately.</li>
     *   <li>If a direct target is registered for {@code (dimensionId, pos)}, returns it.</li>
     *   <li>Consults registered {@link RemoteStationAdapter}s in ascending priority order.</li>
     * </ol>
     */
    public Optional<RemoteStationTarget> resolve(
            String dimensionId,
            BlockPos3i pos,
            String blockId,
            Object hostObject
    ) {
        Objects.requireNonNull(dimensionId, "dimensionId");
        Objects.requireNonNull(pos, "pos");
        if (hostObject instanceof RemoteStationTarget direct) {
            return Optional.of(direct);
        }
        String normDim = dimensionId.trim();
        RemoteStationTarget registered = directTargets.get(new StationKey(normDim, pos));
        if (registered != null) {
            return Optional.of(registered);
        }
        String normBlock = blockId == null ? "" : blockId.trim().toLowerCase(Locale.ROOT);
        List<RemoteStationAdapter> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(adapters);
        }
        for (RemoteStationAdapter adapter : snapshot) {
            Optional<RemoteStationTarget> adapted = adapter.adapt(normDim, pos, normBlock, hostObject);
            if (adapted != null && adapted.isPresent()) {
                return adapted;
            }
        }
        return Optional.empty();
    }

    /** Clears all registered adapters and direct targets. */
    public synchronized void resetToDefaults() {
        adapters.clear();
        directTargets.clear();
    }

    private static String normalizeId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
