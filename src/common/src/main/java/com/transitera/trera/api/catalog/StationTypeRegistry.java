package com.transitera.trera.api.catalog;

import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationType;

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
 * Thread-safe four-layer registry of logistics station types ({@code built-in < SPI/API < datapack < config}).
 *
 * <p>Pre-seeded with {@code trera:smart_port} and both drone terminals.
 */
public final class StationTypeRegistry {

    /** Built-in Smart Port station specification. */
    public static final StationTypeSpec BUILTIN_SMART_PORT = new StationTypeSpec(
            LogisticsConstants.SMART_PORT_ID,
            LogisticsConstants.SMART_PORT_ID,
            "block.trera.smart_port",
            0,
            Set.of(VehicleSpecRegistry.ELECTRIC_CARGO_BOAT_ID),
            true
    );

    /** Built-in Cargo Station specification. */
    public static final StationTypeSpec BUILTIN_CARGO_STATION = new StationTypeSpec(
            LogisticsConstants.CARGO_STATION_ID,
            LogisticsConstants.CARGO_STATION_ID,
            "block.trera.cargo_station",
            LogisticsConstants.CARGO_STATION_DRONE_BAYS,
            Set.of(VehicleSpecRegistry.STANDARD_DRONE_ID, VehicleSpecRegistry.HEAVY_DRONE_ID),
            false
    );

    /** Built-in Energy Transport Station specification. */
    public static final StationTypeSpec BUILTIN_ENERGY_STATION = new StationTypeSpec(
            LogisticsConstants.ENERGY_STATION_ID,
            LogisticsConstants.ENERGY_STATION_ID,
            "block.trera.energy_station",
            LogisticsConstants.CARGO_STATION_DRONE_BAYS,
            Set.of(VehicleSpecRegistry.STANDARD_DRONE_ID, VehicleSpecRegistry.HEAVY_DRONE_ID),
            false
    );

    private static final StationTypeRegistry GLOBAL = createDefault();

    /** @return shared global {@link StationTypeRegistry} instance */
    public static StationTypeRegistry global() {
        return GLOBAL;
    }

    private final Map<String, StationTypeSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, StationTypeSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, StationTypeSpec> datapack = new LinkedHashMap<>();
    private final Map<String, StationTypeSpec> config = new LinkedHashMap<>();
    private final Set<String> datapackDisabled = new LinkedHashSet<>();
    private final Set<String> configDisabled = new LinkedHashSet<>();

    /** Creates an empty station type registry. */
    public StationTypeRegistry() {
    }

    /** @return registry pre-seeded with all built-in stations */
    public static StationTypeRegistry createDefault() {
        StationTypeRegistry registry = new StationTypeRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /** Populates all built-in station specifications. */
    public synchronized void registerBuiltInDefaults() {
        builtIn.put(BUILTIN_SMART_PORT.stationTypeId(), BUILTIN_SMART_PORT);
        builtIn.put(BUILTIN_CARGO_STATION.stationTypeId(), BUILTIN_CARGO_STATION);
        builtIn.put(BUILTIN_ENERGY_STATION.stationTypeId(), BUILTIN_ENERGY_STATION);
    }

    /** Registers a station type in the {@link RegistrationLayer#SPI_API} layer. */
    public void register(StationTypeSpec spec) {
        register(RegistrationLayer.SPI_API, spec);
    }

    /** Registers a station type in the {@link RegistrationLayer#DATAPACK} layer. */
    public void registerDatapack(StationTypeSpec spec) {
        register(RegistrationLayer.DATAPACK, spec);
    }

    /** Registers a station type in the {@link RegistrationLayer#CONFIG} layer. */
    public void registerConfig(StationTypeSpec spec) {
        register(RegistrationLayer.CONFIG, spec);
    }

    /** Registers a station type into an explicit precedence layer. */
    public synchronized void register(RegistrationLayer layer, StationTypeSpec spec) {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(spec, "spec");
        switch (layer) {
            case BUILT_IN -> RegistrationScope.put(this, builtIn, spec.stationTypeId(), spec);
            case SPI_API -> RegistrationScope.put(this, spiAndApi, spec.stationTypeId(), spec);
            case DATAPACK -> {
                RegistrationScope.membership(this, datapackDisabled, spec.stationTypeId(), false);
                RegistrationScope.put(this, datapack, spec.stationTypeId(), spec);
            }
            case CONFIG -> {
                RegistrationScope.membership(this, configDisabled, spec.stationTypeId(), false);
                RegistrationScope.put(this, config, spec.stationTypeId(), spec);
            }
        }
    }

    /** Removes a station type from the {@link RegistrationLayer#SPI_API} layer. */
    public synchronized boolean unregister(String stationTypeId) {
        String norm = normalize(stationTypeId);
        return !norm.isEmpty() && spiAndApi.remove(norm) != null;
    }

    /** Disables a station type in a reloadable layer. */
    public synchronized void disable(RegistrationLayer layer, String stationTypeId) {
        Objects.requireNonNull(layer, "layer");
        String norm = normalize(stationTypeId);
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

    /** Looks up an active station type by its canonical {@code stationTypeId}. */
    public synchronized Optional<StationTypeSpec> get(String stationTypeId) {
        String norm = normalize(stationTypeId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(norm));
    }

    /** Looks up an active station type by its qualified {@code blockId}. */
    public synchronized Optional<StationTypeSpec> findByBlockId(String blockId) {
        String norm = normalize(blockId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        for (StationTypeSpec spec : effectiveMap().values()) {
            if (spec.blockId().equals(norm)) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /** Resolves the active {@link StationTypeSpec} for a built-in {@link StationType}. */
    public synchronized StationTypeSpec fromStationType(StationType type) {
        Objects.requireNonNull(type, "type");
        StationTypeSpec active = effectiveMap().get(type.blockId());
        if (active != null) {
            return active;
        }
        return switch (type) {
            case SMART_PORT -> BUILTIN_SMART_PORT;
            case CARGO_STATION -> BUILTIN_CARGO_STATION;
            case ENERGY_STATION -> BUILTIN_ENERGY_STATION;
        };
    }

    /**
     * Checks whether {@code stationTypeId} supports {@code vehicleId}, considering both explicit
     * {@link StationTypeSpec#supportedVehicleIds()} and registered {@link VehicleSpec#stationTypeId()}.
     */
    public synchronized boolean supportsVehicle(String stationTypeId, String vehicleId) {
        String normStation = normalize(stationTypeId);
        String normVehicle = normalize(vehicleId);
        if (normStation.isEmpty() || normVehicle.isEmpty()) {
            return false;
        }
        StationTypeSpec stationSpec = effectiveMap().get(normStation);
        if (stationSpec == null) {
            return false;
        }
        if (stationSpec.supportsVehicle(normVehicle)) {
            return true;
        }
        Optional<VehicleSpec> vehicleSpec = VehicleSpecRegistry.global().get(normVehicle);
        return vehicleSpec.isPresent() && stationSpec.supportsVehicle(vehicleSpec.get());
    }

    /** Returns the winning {@link RegistrationLayer} for {@code stationTypeId}. */
    public synchronized Optional<RegistrationLayer> layerOf(String stationTypeId) {
        String norm = normalize(stationTypeId);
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

    /** Returns all active station type specifications. */
    public synchronized List<StationTypeSpec> all() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /** Clears reloadable datapack and config layers. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        datapackDisabled.clear();
        configDisabled.clear();
    }

    /** Resets all layers back to built-in defaults. */
    public synchronized void resetToDefaults() {
        builtIn.clear();
        spiAndApi.clear();
        datapack.clear();
        config.clear();
        datapackDisabled.clear();
        configDisabled.clear();
        registerBuiltInDefaults();
    }

    private Map<String, StationTypeSpec> effectiveMap() {
        Map<String, StationTypeSpec> merged = new LinkedHashMap<>(builtIn);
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
