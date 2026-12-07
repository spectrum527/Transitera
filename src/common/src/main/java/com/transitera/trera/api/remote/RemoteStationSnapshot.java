package com.transitera.trera.api.remote;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.StationType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable telemetry and identity snapshot of a logistics station discovered via a
 * Communication Base Station and Operation Terminal or {@link RemoteStationRegistry}.
 *
 * @param dimensionId   dimension resource key
 * @param pos           station block position
 * @param stationTypeId canonical station type ID (e.g. {@code "trera:smart_port"} or {@code "addon:rail_depot"})
 * @param blockId       qualified block registry ID
 * @param customName    player-configured label (empty string if unnamed)
 * @param online        {@code true} when the station/uplink is online and ready for remote interaction
 * @param statusKey     localization key or machine-readable status code
 * @param storedEu      current stored EU ({@code >= 0})
 * @param maxEu         maximum EU buffer capacity ({@code >= 0})
 * @param metadata      immutable custom extension metadata map
 */
public record RemoteStationSnapshot(
        String dimensionId,
        BlockPos3i pos,
        String stationTypeId,
        String blockId,
        String customName,
        boolean online,
        String statusKey,
        double storedEu,
        double maxEu,
        Map<String, String> metadata
) {

    public RemoteStationSnapshot {
        Objects.requireNonNull(dimensionId, "dimensionId");
        dimensionId = dimensionId.trim();
        if (dimensionId.isEmpty()) {
            throw new IllegalArgumentException("dimensionId must not be blank");
        }
        Objects.requireNonNull(pos, "pos");
        stationTypeId = normalizeRequired(stationTypeId, "stationTypeId");
        blockId = blockId == null || blockId.isBlank()
                ? stationTypeId
                : blockId.trim().toLowerCase(Locale.ROOT);
        customName = customName == null ? "" : customName;
        statusKey = statusKey == null ? "" : statusKey.trim();
        storedEu = (!Double.isFinite(storedEu) || storedEu < 0.0) ? 0.0 : storedEu;
        maxEu = (!Double.isFinite(maxEu) || maxEu < 0.0) ? 0.0 : maxEu;
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Convenience constructor with empty metadata. */
    public RemoteStationSnapshot(
            String dimensionId,
            BlockPos3i pos,
            String stationTypeId,
            String blockId,
            String customName,
            boolean online,
            String statusKey,
            double storedEu,
            double maxEu
    ) {
        this(dimensionId, pos, stationTypeId, blockId, customName, online, statusKey, storedEu, maxEu, Map.of());
    }

    /**
     * Resolves the corresponding built-in {@link StationType} if this station is a Smart Port
     * or Cargo Station.
     */
    public Optional<StationType> legacyStationType() {
        Optional<StationType> byBlock = StationType.fromBlockId(blockId);
        return byBlock.isPresent() ? byBlock : StationType.fromBlockId(stationTypeId);
    }

    /** Returns {@code customName} when non-blank, otherwise formatted coordinates {@code "(x, y, z)"}. */
    public String displayTitle() {
        if (!customName.isBlank()) {
            return customName;
        }
        return "(" + pos.x() + ", " + pos.y() + ", " + pos.z() + ")";
    }

    private static String normalizeRequired(String raw, String name) {
        Objects.requireNonNull(raw, name + " must not be null");
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if (norm.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return norm;
    }
}
