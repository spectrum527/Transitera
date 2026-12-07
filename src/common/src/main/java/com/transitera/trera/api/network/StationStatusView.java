package com.transitera.trera.api.network;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable read-only view of a logistics station returned by {@link LogisticsNetworkApi} for both
 * loaded and unloaded chunks (designed for Computera peripherals, Monetera's {@code LogisticsProvider},
 * commands, and third-party addons).
 *
 * @param dimensionId           dimension resource key
 * @param pos                   station block position
 * @param stationTypeId         canonical lowercase station type ID
 * @param legacyType            built-in {@link StationType} (nullable for custom addon station types)
 * @param customName            player-configured label (empty if unnamed)
 * @param waterBerthPos         adjacent navigable water berth block (nullable)
 * @param maxBays               maximum vehicle bays ({@code >= 0})
 * @param dockedDrones          currently parked drones ({@code >= 0})
 * @param reservedInboundDrones bays reserved for inbound drones ({@code >= 0})
 * @param freeBays              available free bays ({@code >= 0})
 * @param chunkLoaded           {@code true} if the station chunk is currently loaded
 * @param storedEu              current stored EU, or {@code -1.0} if unloaded/unavailable
 * @param maxEu                 maximum EU buffer capacity, or {@code -1.0} if unloaded/unavailable
 * @param rfChipId              installed RF chip item/spec ID (empty if none or unavailable)
 * @param configuredTargetPos   currently configured target station coordinates (nullable)
 * @param autoReturn            whether auto-return is enabled (false if unloaded/unknown)
 * @param metadata              immutable custom extension metadata map
 */
public record StationStatusView(
        String dimensionId,
        BlockPos3i pos,
        String stationTypeId,
        StationType legacyType,
        String customName,
        BlockPos3i waterBerthPos,
        int maxBays,
        int dockedDrones,
        int reservedInboundDrones,
        int freeBays,
        boolean chunkLoaded,
        double storedEu,
        double maxEu,
        String rfChipId,
        BlockPos3i configuredTargetPos,
        boolean autoReturn,
        Map<String, String> metadata
) {

    public StationStatusView {
        Objects.requireNonNull(dimensionId, "dimensionId");
        dimensionId = dimensionId.trim();
        if (dimensionId.isEmpty()) {
            throw new IllegalArgumentException("dimensionId must not be blank");
        }
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(stationTypeId, "stationTypeId");
        stationTypeId = stationTypeId.trim().toLowerCase(Locale.ROOT);
        if (stationTypeId.isEmpty()) {
            throw new IllegalArgumentException("stationTypeId must not be blank");
        }
        customName = customName == null ? "" : customName;
        maxBays = Math.max(0, maxBays);
        dockedDrones = Math.max(0, dockedDrones);
        reservedInboundDrones = Math.max(0, reservedInboundDrones);
        freeBays = Math.max(0, freeBays);
        storedEu = Double.isFinite(storedEu) ? storedEu : -1.0;
        maxEu = Double.isFinite(maxEu) ? maxEu : -1.0;
        rfChipId = rfChipId == null ? "" : rfChipId.trim().toLowerCase(Locale.ROOT);
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /**
     * Constructs an unloaded-safe {@link StationStatusView} directly from a {@link StationEntry}
     * stored in {@link com.transitera.trera.core.StationRegistry}.
     */
    public static StationStatusView fromStationEntry(
            String dimensionId,
            StationEntry entry,
            String stationTypeId,
            Map<String, String> metadata
    ) {
        Objects.requireNonNull(entry, "entry");
        String effectiveTypeId = (stationTypeId == null || stationTypeId.isBlank())
                ? entry.type().blockId()
                : stationTypeId;
        return new StationStatusView(
                dimensionId,
                entry.pos(),
                effectiveTypeId,
                entry.type(),
                entry.customName(),
                entry.waterBerthPos(),
                entry.maxDroneBays(),
                entry.dockedDrones(),
                entry.reservedInboundDrones(),
                entry.freeBays(),
                false,
                -1.0,
                -1.0,
                "",
                null,
                false,
                metadata
        );
    }

    /** Convenience factory from a {@link StationEntry} with default station type ID and empty metadata. */
    public static StationStatusView fromStationEntry(String dimensionId, StationEntry entry) {
        return fromStationEntry(dimensionId, entry, null, Map.of());
    }

    /** Returns {@code customName} if non-blank, otherwise formatted block coordinates. */
    public String displayName() {
        if (!customName.isBlank()) {
            return customName;
        }
        return "(" + pos.x() + ", " + pos.y() + ", " + pos.z() + ")";
    }
}
