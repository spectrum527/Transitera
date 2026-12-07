package com.transitera.trera.api.catalog;

import com.transitera.trera.core.StationType;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable open specification for a logistics station type supported by Transitera.
 *
 * <p>Built-in entries represent {@code trera:smart_port} and {@code trera:cargo_station}.
 * Addons and datapacks may register custom station blocks (e.g. rail depots, airship docks,
 * submarine pens) via {@link StationTypeRegistry}.
 *
 * @param stationTypeId       canonical lowercase station type ID (e.g. {@code "trera:smart_port"})
 * @param blockId             qualified block registry ID
 * @param displayTypeId       localization key or UI display type identifier
 * @param maxBays             maximum physical vehicle landing bays ({@code >= 0})
 * @param supportedVehicleIds normalized unmodifiable set of supported vehicle IDs
 * @param waterBerthRequired  {@code true} if the station requires an adjacent navigable waterway berth
 * @param metadata            immutable custom extension metadata map
 */
public record StationTypeSpec(
        String stationTypeId,
        String blockId,
        String displayTypeId,
        int maxBays,
        Set<String> supportedVehicleIds,
        boolean waterBerthRequired,
        Map<String, String> metadata
) {

    /**
     * Compact constructor validating invariants and copying collections defensively.
     */
    public StationTypeSpec {
        stationTypeId = normalizeRequired(stationTypeId, "stationTypeId");
        blockId = normalizeRequired(blockId, "blockId");
        displayTypeId = displayTypeId == null || displayTypeId.isBlank()
                ? stationTypeId
                : displayTypeId.trim();
        if (maxBays < 0) {
            throw new IllegalArgumentException("maxBays must be >= 0, got " + maxBays);
        }
        Set<String> normalizedVehicles = new LinkedHashSet<>();
        if (supportedVehicleIds != null) {
            for (String id : supportedVehicleIds) {
                if (id != null && !id.isBlank()) {
                    normalizedVehicles.add(id.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        supportedVehicleIds = Collections.unmodifiableSet(normalizedVehicles);
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Convenience constructor with empty metadata. */
    public StationTypeSpec(
            String stationTypeId,
            String blockId,
            String displayTypeId,
            int maxBays,
            Set<String> supportedVehicleIds,
            boolean waterBerthRequired
    ) {
        this(stationTypeId, blockId, displayTypeId, maxBays, supportedVehicleIds, waterBerthRequired, Map.of());
    }

    /**
     * Returns {@code true} if {@code vehicleId} is explicitly listed in {@link #supportedVehicleIds()}.
     *
     * @param vehicleId canonical vehicle ID
     * @return {@code true} if supported
     */
    public boolean supportsVehicle(String vehicleId) {
        if (vehicleId == null || vehicleId.isBlank()) {
            return false;
        }
        return supportedVehicleIds.contains(vehicleId.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Returns {@code true} if {@code spec} is supported either by explicit listing in
     * {@link #supportedVehicleIds()} or by matching {@link VehicleSpec#stationTypeId()}.
     *
     * @param spec vehicle specification
     * @return {@code true} if compatible
     */
    public boolean supportsVehicle(VehicleSpec spec) {
        if (spec == null) {
            return false;
        }
        return supportedVehicleIds.contains(spec.vehicleId())
                || stationTypeId.equals(spec.stationTypeId());
    }

    /**
     * Resolves the corresponding built-in {@link StationType}, if this spec maps to one.
     *
     * @return legacy {@link StationType} or empty for custom addon station types
     */
    public Optional<StationType> legacyStationType() {
        return StationType.fromBlockId(blockId);
    }

    /** Creates a fluent builder for {@link StationTypeSpec}. */
    public static Builder builder(String stationTypeId, String blockId) {
        return new Builder(stationTypeId, blockId);
    }

    /** Creates a builder pre-populated with all fields of this spec. */
    public Builder toBuilder() {
        return new Builder(stationTypeId, blockId)
                .displayTypeId(displayTypeId)
                .maxBays(maxBays)
                .supportedVehicleIds(supportedVehicleIds)
                .waterBerthRequired(waterBerthRequired)
                .metadata(metadata);
    }

    private static String normalizeRequired(String raw, String name) {
        Objects.requireNonNull(raw, name + " must not be null");
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    /** Fluent builder for {@link StationTypeSpec}. */
    public static final class Builder {
        private final String stationTypeId;
        private final String blockId;
        private String displayTypeId;
        private int maxBays = 0;
        private final Set<String> supportedVehicleIds = new LinkedHashSet<>();
        private boolean waterBerthRequired = false;
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder(String stationTypeId, String blockId) {
            this.stationTypeId = normalizeRequired(stationTypeId, "stationTypeId");
            this.blockId = normalizeRequired(blockId, "blockId");
            this.displayTypeId = this.stationTypeId;
        }

        public Builder displayTypeId(String displayTypeId) {
            this.displayTypeId = displayTypeId;
            return this;
        }

        public Builder maxBays(int maxBays) {
            this.maxBays = maxBays;
            return this;
        }

        public Builder addSupportedVehicle(String vehicleId) {
            if (vehicleId != null && !vehicleId.isBlank()) {
                this.supportedVehicleIds.add(vehicleId.trim().toLowerCase(Locale.ROOT));
            }
            return this;
        }

        public Builder supportedVehicleIds(Collection<String> vehicleIds) {
            this.supportedVehicleIds.clear();
            if (vehicleIds != null) {
                for (String id : vehicleIds) {
                    addSupportedVehicle(id);
                }
            }
            return this;
        }

        public Builder waterBerthRequired(boolean waterBerthRequired) {
            this.waterBerthRequired = waterBerthRequired;
            return this;
        }

        public Builder metadata(String key, String value) {
            Objects.requireNonNull(key, "key");
            if (value == null) {
                this.metadata.remove(key);
            } else {
                this.metadata.put(key, value);
            }
            return this;
        }

        public Builder metadata(Map<String, String> entries) {
            if (entries != null) {
                this.metadata.putAll(entries);
            }
            return this;
        }

        public StationTypeSpec build() {
            return new StationTypeSpec(
                    stationTypeId,
                    blockId,
                    displayTypeId,
                    maxBays,
                    supportedVehicleIds,
                    waterBerthRequired,
                    metadata
            );
        }
    }
}
