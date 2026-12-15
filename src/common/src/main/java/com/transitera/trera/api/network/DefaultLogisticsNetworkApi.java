package com.transitera.trera.api.network;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.api.event.TransitCancelEvent;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default thread-safe {@link LogisticsNetworkApi} implementation backed by a concurrent map of
 * per-dimension {@link LogisticsNetworkBackend} instances.
 */
public final class DefaultLogisticsNetworkApi implements LogisticsNetworkApi {

    private static final DefaultLogisticsNetworkApi GLOBAL = new DefaultLogisticsNetworkApi();

    /** @return shared global {@link DefaultLogisticsNetworkApi} instance */
    public static DefaultLogisticsNetworkApi global() {
        return GLOBAL;
    }

    private final Map<String, LogisticsNetworkBackend> backends = new ConcurrentHashMap<>();

    /** Creates an isolated network API instance (e.g. for unit tests). */
    public DefaultLogisticsNetworkApi() {
    }

    @Override
    public void registerBackend(LogisticsNetworkBackend backend) {
        Objects.requireNonNull(backend, "backend");
        String dim = normalizeDimension(backend.dimensionId());
        if (dim.isEmpty()) {
            throw new IllegalArgumentException("backend.dimensionId() must not be blank");
        }
        RegistrationScope.put(this, backends, dim, backend);
    }

    @Override
    public boolean unregisterBackend(String dimensionId) {
        String dim = normalizeDimension(dimensionId);
        return !dim.isEmpty() && backends.remove(dim) != null;
    }

    @Override
    public void clearBackends() {
        backends.clear();
    }

    @Override
    public Set<String> registeredDimensions() {
        List<String> keys = new ArrayList<>(backends.keySet());
        Collections.sort(keys);
        return Collections.unmodifiableSet(new LinkedHashSet<>(keys));
    }

    @Override
    public Optional<LogisticsNetworkBackend> backend(String dimensionId) {
        String dim = normalizeDimension(dimensionId);
        return dim.isEmpty() ? Optional.empty() : Optional.ofNullable(backends.get(dim));
    }

    @Override
    public List<StationStatusView> listAllStations() {
        List<StationStatusView> all = new ArrayList<>();
        for (String dim : registeredDimensions()) {
            LogisticsNetworkBackend backend = backends.get(dim);
            if (backend != null) {
                all.addAll(backend.listStations());
            }
        }
        return Collections.unmodifiableList(all);
    }

    @Override
    public List<StationStatusView> listStations(String dimensionId) {
        return backend(dimensionId).map(LogisticsNetworkBackend::listStations).orElse(List.of());
    }

    @Override
    public List<StationStatusView> findStationsWithinRadius(
            String dimensionId,
            BlockPos3i center,
            int radiusBlocks
    ) {
        Objects.requireNonNull(center, "center");
        if (radiusBlocks < 0) {
            throw new IllegalArgumentException("radiusBlocks must be >= 0, got " + radiusBlocks);
        }
        return backend(dimensionId)
                .map(b -> b.findStationsWithinRadius(center, radiusBlocks))
                .orElse(List.of());
    }

    @Override
    public Optional<StationStatusView> getStation(String dimensionId, BlockPos3i pos) {
        Objects.requireNonNull(pos, "pos");
        return backend(dimensionId).flatMap(b -> b.getStation(pos));
    }

    @Override
    public List<TransitStatusView> listAllActiveTransits() {
        List<TransitStatusView> all = new ArrayList<>();
        for (String dim : registeredDimensions()) {
            LogisticsNetworkBackend backend = backends.get(dim);
            if (backend != null) {
                all.addAll(backend.listActiveTransits());
            }
        }
        return Collections.unmodifiableList(all);
    }

    @Override
    public List<TransitStatusView> listActiveTransits(String dimensionId) {
        return backend(dimensionId).map(LogisticsNetworkBackend::listActiveTransits).orElse(List.of());
    }

    @Override
    public Optional<TransitStatusView> getTransit(UUID transitId) {
        Objects.requireNonNull(transitId, "transitId");
        for (String dim : registeredDimensions()) {
            LogisticsNetworkBackend backend = backends.get(dim);
            if (backend != null) {
                Optional<TransitStatusView> found = backend.getTransit(transitId);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<TransitStatusView> getTransit(String dimensionId, UUID transitId) {
        Objects.requireNonNull(transitId, "transitId");
        return backend(dimensionId).flatMap(b -> b.getTransit(transitId));
    }

    @Override
    public FreightQuoteResult quoteFreight(
            String dimensionId,
            BlockPos3i originPos,
            BlockPos3i targetPos,
            String vehicleId,
            boolean autoReturn
    ) {
        Optional<LogisticsNetworkBackend> backendOpt = backend(dimensionId);
        if (backendOpt.isEmpty()) {
            return FreightQuoteResult.undeliverable(
                    DispatchFailure.TARGET_NOT_FOUND,
                    "Dimension backend not loaded: " + dimensionId
            );
        }
        return backendOpt.get().quoteFreight(originPos, targetPos, vehicleId, autoReturn);
    }

    @Override
    public boolean updateStationTarget(
            String dimensionId,
            BlockPos3i stationPos,
            BlockPos3i targetPos,
            Boolean autoReturn
    ) {
        Objects.requireNonNull(stationPos, "stationPos");
        return backend(dimensionId)
                .map(b -> b.updateStationTarget(stationPos, targetPos, autoReturn))
                .orElse(false);
    }

    @Override
    public NetworkDispatchOutcome dispatch(NetworkDispatchRequest request) {
        Objects.requireNonNull(request, "request");
        Optional<LogisticsNetworkBackend> backendOpt = backend(request.dimensionId());
        if (backendOpt.isEmpty()) {
            return NetworkDispatchOutcome.fail(
                    DispatchFailure.TARGET_NOT_FOUND,
                    DispatchFailure.TARGET_NOT_FOUND.translationKey(),
                    "Dimension backend not loaded: " + request.dimensionId()
            );
        }
        return backendOpt.get().dispatch(request);
    }

    @Override
    public boolean cancelTransit(
            String dimensionId,
            UUID transitId,
            TransitCancelEvent.CancelReason reason
    ) {
        Objects.requireNonNull(transitId, "transitId");
        Objects.requireNonNull(reason, "reason");
        return backend(dimensionId)
                .map(b -> b.cancelTransit(transitId, reason))
                .orElse(false);
    }

    @Override
    public boolean cancelTransit(UUID transitId, TransitCancelEvent.CancelReason reason) {
        Objects.requireNonNull(transitId, "transitId");
        Objects.requireNonNull(reason, "reason");
        for (String dim : registeredDimensions()) {
            LogisticsNetworkBackend backend = backends.get(dim);
            if (backend != null && backend.cancelTransit(transitId, reason)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeDimension(String dimensionId) {
        return dimensionId == null ? "" : dimensionId.trim();
    }
}
