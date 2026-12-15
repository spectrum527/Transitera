package com.transitera.trera.api.catalog;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.VehicleKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Thread-safe four-layer registry of autonomous logistics vehicles ({@code built-in < SPI/API < datapack < config}).
 *
 * <p>Pre-seeded with Transitera's three built-in vehicles:
 * {@link #ELECTRIC_CARGO_BOAT_ID}, {@link #STANDARD_DRONE_ID}, and {@link #HEAVY_DRONE_ID}.
 */
public final class VehicleSpecRegistry {

    /** Canonical built-in vehicle ID for the Electric Smart Cargo Boat. */
    public static final String ELECTRIC_CARGO_BOAT_ID = LogisticsConstants.ELECTRIC_CARGO_BOAT_ID;

    /** Canonical built-in vehicle ID for the Standard Transport Drone. */
    public static final String STANDARD_DRONE_ID = "trera:standard_drone";

    /** Canonical built-in vehicle ID for the Heavy Transport Drone. */
    public static final String HEAVY_DRONE_ID = "trera:heavy_drone";

    /** Built-in default specification for {@link VehicleKind#ELECTRIC_CARGO_BOAT}. */
    public static final VehicleSpec BUILTIN_ELECTRIC_CARGO_BOAT = new VehicleSpec(
            ELECTRIC_CARGO_BOAT_ID,
            LogisticsConstants.ELECTRIC_CARGO_BOAT_ID,
            LogisticsConstants.ELECTRIC_CARGO_BOAT_ID,
            LogisticsConstants.SMART_PORT_ID,
            LogisticsConstants.BOAT_CARGO_SLOTS,
            LogisticsConstants.BOAT_BASE_SPEED_BLOCKS_PER_TICK,
            1.0,
            false,
            true
    );

    /** Built-in default specification for {@link VehicleKind#STANDARD_DRONE}. */
    public static final VehicleSpec BUILTIN_STANDARD_DRONE = new VehicleSpec(
            STANDARD_DRONE_ID,
            LogisticsConstants.TRANSPORT_DRONE_ID,
            LogisticsConstants.CARGO_DRONE_ENTITY_ID,
            LogisticsConstants.CARGO_STATION_ID,
            LogisticsConstants.STANDARD_DRONE_CARGO_SLOTS,
            LogisticsConstants.STANDARD_DRONE_BASE_SPEED_BLOCKS_PER_TICK,
            1.0,
            true,
            false
    );

    /** Built-in default specification for {@link VehicleKind#HEAVY_DRONE}. */
    public static final VehicleSpec BUILTIN_HEAVY_DRONE = new VehicleSpec(
            HEAVY_DRONE_ID,
            LogisticsConstants.HEAVY_TRANSPORT_DRONE_ID,
            LogisticsConstants.CARGO_DRONE_ENTITY_ID,
            LogisticsConstants.CARGO_STATION_ID,
            LogisticsConstants.HEAVY_DRONE_CARGO_SLOTS,
            LogisticsConstants.HEAVY_DRONE_BASE_SPEED_BLOCKS_PER_TICK,
            LogisticsConstants.HEAVY_DRONE_ENERGY_MULTIPLIER,
            true,
            false
    );

    private static final VehicleSpecRegistry GLOBAL = createDefault();

    /** @return shared global {@link VehicleSpecRegistry} instance */
    public static VehicleSpecRegistry global() {
        return GLOBAL;
    }

    private final Map<String, VehicleSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, VehicleSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, VehicleSpec> datapack = new LinkedHashMap<>();
    private final Map<String, VehicleSpec> config = new LinkedHashMap<>();
    private final Set<String> datapackDisabled = new LinkedHashSet<>();
    private final Set<String> configDisabled = new LinkedHashSet<>();

    /** Creates an empty vehicle registry. Use {@link #createDefault()} for built-ins. */
    public VehicleSpecRegistry() {
    }

    /** @return registry pre-seeded with built-in boat and drone specifications */
    public static VehicleSpecRegistry createDefault() {
        VehicleSpecRegistry registry = new VehicleSpecRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /** Seeds the three built-in Transitera vehicles into the {@link RegistrationLayer#BUILT_IN} layer. */
    public synchronized void registerBuiltInDefaults() {
        builtIn.put(BUILTIN_ELECTRIC_CARGO_BOAT.vehicleId(), BUILTIN_ELECTRIC_CARGO_BOAT);
        builtIn.put(BUILTIN_STANDARD_DRONE.vehicleId(), BUILTIN_STANDARD_DRONE);
        builtIn.put(BUILTIN_HEAVY_DRONE.vehicleId(), BUILTIN_HEAVY_DRONE);
    }

    /** Registers a vehicle spec in the {@link RegistrationLayer#SPI_API} layer. */
    public void register(VehicleSpec spec) {
        register(RegistrationLayer.SPI_API, spec);
    }

    /** Registers a vehicle spec in the {@link RegistrationLayer#DATAPACK} layer. */
    public void registerDatapack(VehicleSpec spec) {
        register(RegistrationLayer.DATAPACK, spec);
    }

    /** Registers a vehicle spec in the {@link RegistrationLayer#CONFIG} layer. */
    public void registerConfig(VehicleSpec spec) {
        register(RegistrationLayer.CONFIG, spec);
    }

    /** Registers a vehicle spec into an explicit precedence layer. */
    public synchronized void register(RegistrationLayer layer, VehicleSpec spec) {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(spec, "spec");
        switch (layer) {
            case BUILT_IN -> RegistrationScope.put(this, builtIn, spec.vehicleId(), spec);
            case SPI_API -> RegistrationScope.put(this, spiAndApi, spec.vehicleId(), spec);
            case DATAPACK -> {
                RegistrationScope.membership(this, datapackDisabled, spec.vehicleId(), false);
                RegistrationScope.put(this, datapack, spec.vehicleId(), spec);
            }
            case CONFIG -> {
                RegistrationScope.membership(this, configDisabled, spec.vehicleId(), false);
                RegistrationScope.put(this, config, spec.vehicleId(), spec);
            }
        }
    }

    /** Removes a vehicle spec from the {@link RegistrationLayer#SPI_API} layer. */
    public synchronized boolean unregister(String vehicleId) {
        String norm = normalize(vehicleId);
        return !norm.isEmpty() && spiAndApi.remove(norm) != null;
    }

    /** Disables a vehicle ID in a reloadable layer ({@link RegistrationLayer#DATAPACK} or {@link RegistrationLayer#CONFIG}). */
    public synchronized void disable(RegistrationLayer layer, String vehicleId) {
        Objects.requireNonNull(layer, "layer");
        String norm = normalize(vehicleId);
        if (norm.isEmpty()) {
            return;
        }
        if (layer == RegistrationLayer.DATAPACK) {
            RegistrationScope.put(this, datapack, norm, null);
            RegistrationScope.membership(this, datapackDisabled, norm, true);
        } else if (layer == RegistrationLayer.CONFIG) {
            RegistrationScope.put(this, config, norm, null);
            RegistrationScope.membership(this, configDisabled, norm, true);
        } else {
            throw new IllegalArgumentException("Only DATAPACK or CONFIG layers may disable entries, got " + layer);
        }
    }

    /** Looks up an active vehicle spec by its canonical {@code vehicleId}. */
    public synchronized Optional<VehicleSpec> get(String vehicleId) {
        String norm = normalize(vehicleId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        if (configDisabled.contains(norm)) return Optional.empty();
        if (config.containsKey(norm)) return Optional.of(config.get(norm));
        if (datapackDisabled.contains(norm)) return Optional.empty();
        if (datapack.containsKey(norm)) return Optional.of(datapack.get(norm));
        if (spiAndApi.containsKey(norm)) return Optional.of(spiAndApi.get(norm));
        return Optional.ofNullable(builtIn.get(norm));
    }

    /** Looks up an active vehicle spec by its qualified {@code itemId}. */
    public synchronized Optional<VehicleSpec> findByItemId(String itemId) {
        String norm = normalize(itemId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        for (VehicleSpec spec : effectiveMap().values()) {
            if (spec.itemId().equals(norm)) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the active {@link VehicleSpec} corresponding to a built-in {@link VehicleKind},
     * honoring SPI/datapack/config overrides and falling back to the built-in default if disabled.
     *
     * @param kind legacy vehicle kind
     * @return resolved vehicle specification
     */
    public synchronized VehicleSpec fromVehicleKind(VehicleKind kind) {
        Objects.requireNonNull(kind, "kind");
        String canonicalId = vehicleIdFor(kind);
        VehicleSpec active = effectiveMap().get(canonicalId);
        if (active != null) {
            return active;
        }
        return switch (kind) {
            case ELECTRIC_CARGO_BOAT -> BUILTIN_ELECTRIC_CARGO_BOAT;
            case STANDARD_DRONE -> BUILTIN_STANDARD_DRONE;
            case HEAVY_DRONE -> BUILTIN_HEAVY_DRONE;
        };
    }

    /**
     * Returns the canonical {@code vehicleId} for a built-in {@link VehicleKind}.
     *
     * @param kind vehicle kind
     * @return canonical vehicle ID
     */
    public static String vehicleIdFor(VehicleKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case ELECTRIC_CARGO_BOAT -> ELECTRIC_CARGO_BOAT_ID;
            case STANDARD_DRONE -> STANDARD_DRONE_ID;
            case HEAVY_DRONE -> HEAVY_DRONE_ID;
        };
    }

    /** Returns all active vehicles assigned to {@code stationTypeId}. */
    public synchronized List<VehicleSpec> findByStationType(String stationTypeId) {
        String norm = normalize(stationTypeId);
        if (norm.isEmpty()) {
            return List.of();
        }
        List<VehicleSpec> result = new ArrayList<>();
        for (VehicleSpec spec : effectiveMap().values()) {
            if (spec.stationTypeId().equals(norm)) {
                result.add(spec);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** Returns {@code true} if {@code itemId} matches any active registered vehicle item. */
    public synchronized boolean isRegisteredVehicleItem(String itemId) {
        return findByItemId(itemId).isPresent();
    }

    /** Returns the winning {@link RegistrationLayer} for {@code vehicleId}, or empty if absent/disabled. */
    public synchronized Optional<RegistrationLayer> layerOf(String vehicleId) {
        String norm = normalize(vehicleId);
        if (norm.isEmpty() || configDisabled.contains(norm)) {
            return Optional.empty();
        }
        if (config.containsKey(norm)) {
            return Optional.of(RegistrationLayer.CONFIG);
        }
        if (datapackDisabled.contains(norm)) {
            return Optional.empty();
        }
        if (datapack.containsKey(norm)) {
            return Optional.of(RegistrationLayer.DATAPACK);
        }
        if (spiAndApi.containsKey(norm)) {
            return Optional.of(RegistrationLayer.SPI_API);
        }
        if (builtIn.containsKey(norm)) {
            return Optional.of(RegistrationLayer.BUILT_IN);
        }
        return Optional.empty();
    }

    /** Returns an unmodifiable snapshot of all currently active vehicle specifications. */
    public synchronized List<VehicleSpec> all() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /** Clears reloadable {@link RegistrationLayer#DATAPACK} and {@link RegistrationLayer#CONFIG} layers. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        datapackDisabled.clear();
        configDisabled.clear();
    }

    /** Clears all layers and restores built-in defaults. */
    public synchronized void resetToDefaults() {
        builtIn.clear();
        spiAndApi.clear();
        datapack.clear();
        config.clear();
        datapackDisabled.clear();
        configDisabled.clear();
        registerBuiltInDefaults();
    }

    private Map<String, VehicleSpec> effectiveMap() {
        Map<String, VehicleSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(spiAndApi);
        for (String id : datapackDisabled) {
            merged.remove(id);
        }
        merged.putAll(datapack);
        for (String id : configDisabled) {
            merged.remove(id);
        }
        merged.putAll(config);
        return merged;
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
