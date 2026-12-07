package com.transitera.trera.api.catalog;

import com.transitera.trera.core.VehicleKind;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable open specification for a logistics vehicle supported by Transitera.
 *
 * <p>Built-in entries represent {@code trera:electric_cargo_boat}, {@code trera:standard_drone},
 * and {@code trera:heavy_drone}. Addons and datapacks may register additional custom vehicles or
 * tune built-in specs via {@link VehicleSpecRegistry}.
 *
 * @param vehicleId          canonical lowercase vehicle identifier (e.g. {@code "trera:standard_drone"})
 * @param itemId             qualified item registry ID associated with this vehicle
 * @param entityTypeId       qualified entity type ID spawned when materialized
 * @param stationTypeId      owning station type ID (e.g. {@code "trera:smart_port"} or {@code "trera:cargo_station"})
 * @param cargoSlots         cargo inventory slot count ({@code >= 1})
 * @param baseSpeed          base cruise speed in blocks/tick ({@code > 0})
 * @param energyMultiplier   energy cost multiplier relative to baseline vehicle class ({@code > 0})
 * @param airborne           {@code true} for drones / aircraft, {@code false} for surface watercraft
 * @param rideableWhenDocked {@code true} if players may board while docked/idle
 * @param metadata           immutable custom extension metadata map
 */
public record VehicleSpec(
        String vehicleId,
        String itemId,
        String entityTypeId,
        String stationTypeId,
        int cargoSlots,
        double baseSpeed,
        double energyMultiplier,
        boolean airborne,
        boolean rideableWhenDocked,
        Map<String, String> metadata
) {

    /**
     * Compact constructor validating invariants and normalizing identifiers.
     */
    public VehicleSpec {
        vehicleId = normalizeRequired(vehicleId, "vehicleId");
        itemId = normalizeRequired(itemId, "itemId");
        entityTypeId = normalizeRequired(entityTypeId, "entityTypeId");
        stationTypeId = normalizeRequired(stationTypeId, "stationTypeId");
        if (cargoSlots < 1) {
            throw new IllegalArgumentException("cargoSlots must be >= 1, got " + cargoSlots);
        }
        if (!Double.isFinite(baseSpeed) || baseSpeed <= 0.0) {
            throw new IllegalArgumentException("baseSpeed must be finite and > 0, got " + baseSpeed);
        }
        if (!Double.isFinite(energyMultiplier) || energyMultiplier <= 0.0) {
            throw new IllegalArgumentException("energyMultiplier must be finite and > 0, got " + energyMultiplier);
        }
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /**
     * Convenience constructor with empty metadata.
     */
    public VehicleSpec(
            String vehicleId,
            String itemId,
            String entityTypeId,
            String stationTypeId,
            int cargoSlots,
            double baseSpeed,
            double energyMultiplier,
            boolean airborne,
            boolean rideableWhenDocked
    ) {
        this(
                vehicleId,
                itemId,
                entityTypeId,
                stationTypeId,
                cargoSlots,
                baseSpeed,
                energyMultiplier,
                airborne,
                rideableWhenDocked,
                Map.of()
        );
    }

    /**
     * Returns {@code true} if this vehicle operates on navigable waterways ({@code !airborne}).
     *
     * @return {@code true} for watercraft
     */
    public boolean isWatercraft() {
        return !airborne;
    }

    /**
     * Resolves the corresponding built-in {@link VehicleKind}, if this spec maps to one.
     *
     * @return matching legacy {@link VehicleKind}, or empty for custom addon vehicles
     */
    public Optional<VehicleKind> legacyVehicleKind() {
        return VehicleKind.fromItemId(itemId);
    }

    /**
     * Creates a mutable {@link Builder} initialized with the required identifiers.
     *
     * @param vehicleId     canonical vehicle ID
     * @param itemId        qualified item ID
     * @param stationTypeId owning station type ID
     * @return new builder
     */
    public static Builder builder(String vehicleId, String itemId, String stationTypeId) {
        return new Builder(vehicleId, itemId, stationTypeId);
    }

    /**
     * Creates a {@link Builder} pre-populated with all fields of this spec.
     *
     * @return builder copy
     */
    public Builder toBuilder() {
        return new Builder(vehicleId, itemId, stationTypeId)
                .entityTypeId(entityTypeId)
                .cargoSlots(cargoSlots)
                .baseSpeed(baseSpeed)
                .energyMultiplier(energyMultiplier)
                .airborne(airborne)
                .rideableWhenDocked(rideableWhenDocked)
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

    /**
     * Fluent builder for {@link VehicleSpec}.
     */
    public static final class Builder {
        private final String vehicleId;
        private final String itemId;
        private final String stationTypeId;
        private String entityTypeId;
        private int cargoSlots = 12;
        private double baseSpeed = 0.50;
        private double energyMultiplier = 1.0;
        private boolean airborne = true;
        private boolean rideableWhenDocked = false;
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder(String vehicleId, String itemId, String stationTypeId) {
            this.vehicleId = normalizeRequired(vehicleId, "vehicleId");
            this.itemId = normalizeRequired(itemId, "itemId");
            this.stationTypeId = normalizeRequired(stationTypeId, "stationTypeId");
            this.entityTypeId = this.vehicleId;
        }

        public Builder entityTypeId(String entityTypeId) {
            this.entityTypeId = normalizeRequired(entityTypeId, "entityTypeId");
            return this;
        }

        public Builder cargoSlots(int cargoSlots) {
            this.cargoSlots = cargoSlots;
            return this;
        }

        public Builder baseSpeed(double baseSpeed) {
            this.baseSpeed = baseSpeed;
            return this;
        }

        public Builder energyMultiplier(double energyMultiplier) {
            this.energyMultiplier = energyMultiplier;
            return this;
        }

        public Builder airborne(boolean airborne) {
            this.airborne = airborne;
            return this;
        }

        public Builder rideableWhenDocked(boolean rideableWhenDocked) {
            this.rideableWhenDocked = rideableWhenDocked;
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

        public VehicleSpec build() {
            return new VehicleSpec(
                    vehicleId,
                    itemId,
                    entityTypeId,
                    stationTypeId,
                    cargoSlots,
                    baseSpeed,
                    energyMultiplier,
                    airborne,
                    rideableWhenDocked,
                    metadata
            );
        }
    }
}
