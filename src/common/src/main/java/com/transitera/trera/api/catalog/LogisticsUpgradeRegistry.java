package com.transitera.trera.api.catalog;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.core.LogisticsConstants;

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
 * Thread-safe four-layer registry of station machine upgrades ({@code built-in < SPI/API < datapack < config}).
 *
 * <p>Pre-seeded with all 11 built-in Machinera and Transitera upgrades:
 * transformer, energy storage, overclocker, ejector, advanced ejector, pulling, advanced pulling,
 * redstone inverter, chunk loading, dimension rift and signal amplifier.
 */
public final class LogisticsUpgradeRegistry {

    /** Built-in Machinera Transformer Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_TRANSFORMER =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_TRANSFORMER, LogisticsConstants.UPGRADE_TRANSFORMER)
                    .ioUpgrades(1)
                    .build();

    /** Built-in Machinera Energy Storage Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_ENERGY_STORAGE =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_ENERGY_STORAGE, LogisticsConstants.UPGRADE_ENERGY_STORAGE)
                    .energyStorageBonusFe(LogisticsConstants.ENERGY_STORAGE_BONUS_FE)
                    .build();

    /** Built-in Machinera Overclocker Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_OVERCLOCKER =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_OVERCLOCKER, LogisticsConstants.UPGRADE_OVERCLOCKER)
                    .overclocker(
                            LogisticsConstants.OVERCLOCKER_TRANSFER_BONUS_PER_TICK,
                            LogisticsConstants.OVERCLOCKER_SPEED_BONUS_PER_UPGRADE)
                    .build();

    /** Built-in Machinera Ejector Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_EJECTOR =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_EJECTOR, LogisticsConstants.UPGRADE_EJECTOR)
                    .ejector(true)
                    .build();

    /** Built-in Machinera Advanced Ejector Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_ADVANCED_EJECTOR =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_ADVANCED_EJECTOR, LogisticsConstants.UPGRADE_ADVANCED_EJECTOR)
                    .advancedEjector(true)
                    .build();

    /** Built-in Machinera Pulling Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_PULLING =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_PULLING, LogisticsConstants.UPGRADE_PULLING)
                    .pulling(true)
                    .build();

    /** Built-in Machinera Advanced Pulling Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_ADVANCED_PULLING =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_ADVANCED_PULLING, LogisticsConstants.UPGRADE_ADVANCED_PULLING)
                    .advancedPulling(true)
                    .build();

    /** Built-in Machinera Redstone Inverter Upgrade. */
    public static final LogisticsUpgradeSpec BUILTIN_REDSTONE_INVERTER =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_REDSTONE_INVERTER, LogisticsConstants.UPGRADE_REDSTONE_INVERTER)
                    .redstoneInverter(true)
                    .build();

    /** Built-in Transitera Chunk Loading Upgrade (3x3 chunks, 8 FE/t standby). */
    public static final LogisticsUpgradeSpec BUILTIN_CHUNK_LOADING =
            LogisticsUpgradeSpec.builder(LogisticsConstants.UPGRADE_CHUNK_LOADING, LogisticsConstants.UPGRADE_CHUNK_LOADING)
                    .chunkLoader(
                            LogisticsConstants.CHUNK_LOADER_RADIUS,
                            LogisticsConstants.CHUNK_LOADER_STANDBY_DRAIN_FE_PER_TICK)
                    .build();

    /** Cargo Station only. Rift capability does not stack. */
    public static final LogisticsUpgradeSpec BUILTIN_DIMENSION_RIFT = LogisticsUpgradeSpec.builder(
            LogisticsConstants.UPGRADE_DIMENSION_RIFT, LogisticsConstants.UPGRADE_DIMENSION_RIFT)
            .maxStack(1).build();

    /** Cargo Station only. One stack of up to four signal amplifiers. */
    public static final LogisticsUpgradeSpec BUILTIN_SIGNAL_AMPLIFIER = LogisticsUpgradeSpec.builder(
            LogisticsConstants.UPGRADE_SIGNAL_AMPLIFIER, LogisticsConstants.UPGRADE_SIGNAL_AMPLIFIER)
            .maxStack(LogisticsConstants.MAX_SIGNAL_AMPLIFIERS).build();

    private static final LogisticsUpgradeRegistry GLOBAL = createDefault();

    /** @return shared global {@link LogisticsUpgradeRegistry} instance */
    public static LogisticsUpgradeRegistry global() {
        return GLOBAL;
    }

    private final Map<String, LogisticsUpgradeSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, LogisticsUpgradeSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, LogisticsUpgradeSpec> datapack = new LinkedHashMap<>();
    private final Map<String, LogisticsUpgradeSpec> config = new LinkedHashMap<>();
    private final Set<String> datapackDisabled = new LinkedHashSet<>();
    private final Set<String> configDisabled = new LinkedHashSet<>();

    /** Creates an empty upgrade registry. */
    public LogisticsUpgradeRegistry() {
    }

    /** @return registry pre-seeded with all 11 built-in Machinera/Transitera upgrades */
    public static LogisticsUpgradeRegistry createDefault() {
        LogisticsUpgradeRegistry registry = new LogisticsUpgradeRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /** Populates all 11 built-in Machinera and Transitera machine upgrades. */
    public synchronized void registerBuiltInDefaults() {
        putBuiltIn(BUILTIN_TRANSFORMER);
        putBuiltIn(BUILTIN_ENERGY_STORAGE);
        putBuiltIn(BUILTIN_OVERCLOCKER);
        putBuiltIn(BUILTIN_EJECTOR);
        putBuiltIn(BUILTIN_ADVANCED_EJECTOR);
        putBuiltIn(BUILTIN_PULLING);
        putBuiltIn(BUILTIN_ADVANCED_PULLING);
        putBuiltIn(BUILTIN_REDSTONE_INVERTER);
        putBuiltIn(BUILTIN_CHUNK_LOADING);
        putBuiltIn(BUILTIN_DIMENSION_RIFT);
        putBuiltIn(BUILTIN_SIGNAL_AMPLIFIER);
    }

    private void putBuiltIn(LogisticsUpgradeSpec spec) {
        builtIn.put(spec.upgradeId(), spec);
    }

    /** Registers an upgrade spec in the {@link RegistrationLayer#SPI_API} layer. */
    public void register(LogisticsUpgradeSpec spec) {
        register(RegistrationLayer.SPI_API, spec);
    }

    /** Registers an upgrade spec in the {@link RegistrationLayer#DATAPACK} layer. */
    public void registerDatapack(LogisticsUpgradeSpec spec) {
        register(RegistrationLayer.DATAPACK, spec);
    }

    /** Registers an upgrade spec in the {@link RegistrationLayer#CONFIG} layer. */
    public void registerConfig(LogisticsUpgradeSpec spec) {
        register(RegistrationLayer.CONFIG, spec);
    }

    /** Registers an upgrade spec into an explicit precedence layer. */
    public synchronized void register(RegistrationLayer layer, LogisticsUpgradeSpec spec) {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(spec, "spec");
        switch (layer) {
            case BUILT_IN -> RegistrationScope.put(this, builtIn, spec.upgradeId(), spec);
            case SPI_API -> RegistrationScope.put(this, spiAndApi, spec.upgradeId(), spec);
            case DATAPACK -> {
                RegistrationScope.membership(this, datapackDisabled, spec.upgradeId(), false);
                RegistrationScope.put(this, datapack, spec.upgradeId(), spec);
            }
            case CONFIG -> {
                RegistrationScope.membership(this, configDisabled, spec.upgradeId(), false);
                RegistrationScope.put(this, config, spec.upgradeId(), spec);
            }
        }
    }

    /** Removes an upgrade spec from the {@link RegistrationLayer#SPI_API} layer. */
    public synchronized boolean unregister(String upgradeId) {
        String norm = normalize(upgradeId);
        return !norm.isEmpty() && spiAndApi.remove(norm) != null;
    }

    /** Disables an upgrade ID in a reloadable layer. */
    public synchronized void disable(RegistrationLayer layer, String upgradeId) {
        Objects.requireNonNull(layer, "layer");
        String norm = normalize(upgradeId);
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

    /** Looks up an active upgrade spec by canonical {@code upgradeId}. */
    public synchronized Optional<LogisticsUpgradeSpec> get(String upgradeId) {
        String norm = normalize(upgradeId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(norm));
    }

    /** Looks up an active upgrade spec by qualified {@code itemId}. */
    public synchronized Optional<LogisticsUpgradeSpec> findByItemId(String itemId) {
        String norm = normalize(itemId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        Map<String, LogisticsUpgradeSpec> active = effectiveMap();
        LogisticsUpgradeSpec direct = active.get(norm);
        if (direct != null && direct.itemId().equals(norm)) {
            return Optional.of(direct);
        }
        for (LogisticsUpgradeSpec spec : active.values()) {
            if (!spec.isTag() && spec.itemId().equals(norm)) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /** Returns {@code true} if {@code itemId} matches any active registered station upgrade. */
    public synchronized boolean isSupportedUpgrade(String itemId) {
        return findByItemId(itemId).isPresent();
    }

    /** Returns an unmodifiable set of all currently active non-tag upgrade item IDs. */
    public synchronized Set<String> supportedItemIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (LogisticsUpgradeSpec spec : effectiveMap().values()) {
            if (!spec.isTag()) {
                ids.add(spec.itemId());
            }
        }
        return Collections.unmodifiableSet(ids);
    }

    /** Returns the winning {@link RegistrationLayer} for {@code upgradeId}. */
    public synchronized Optional<RegistrationLayer> layerOf(String upgradeId) {
        String norm = normalize(upgradeId);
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

    /** Returns all active upgrade specifications. */
    public synchronized List<LogisticsUpgradeSpec> all() {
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

    private Map<String, LogisticsUpgradeSpec> effectiveMap() {
        Map<String, LogisticsUpgradeSpec> merged = new LinkedHashMap<>(builtIn);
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
