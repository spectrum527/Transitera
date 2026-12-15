package com.transitera.trera.api.catalog;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.RfChipTier;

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
 * Thread-safe four-layer registry of RF/Quantum chips ({@code built-in < SPI/API < datapack < config}).
 *
 * <p>Pre-seeded with {@code trera:rf_chip_1} (256m), {@code trera:rf_chip_2} (512m), and
 * {@code trera:rf_chip_3} (1024m).
 */
public final class RfChipRegistry {

    /** Built-in RF Chip Tier I (256 blocks). */
    public static final RfChipSpec BUILTIN_TIER_1 = new RfChipSpec(
            LogisticsConstants.RF_CHIP_1_ID,
            LogisticsConstants.RF_CHIP_1_ID,
            1,
            LogisticsConstants.DRONE_RANGE_BAND_1,
            1.0,
            false
    );

    /** Built-in RF Chip Tier II (512 blocks). */
    public static final RfChipSpec BUILTIN_TIER_2 = new RfChipSpec(
            LogisticsConstants.RF_CHIP_2_ID,
            LogisticsConstants.RF_CHIP_2_ID,
            2,
            LogisticsConstants.DRONE_RANGE_BAND_2,
            1.0,
            false
    );

    /** Built-in RF Chip Tier III (1024 blocks). */
    public static final RfChipSpec BUILTIN_TIER_3 = new RfChipSpec(
            LogisticsConstants.RF_CHIP_3_ID,
            LogisticsConstants.RF_CHIP_3_ID,
            3,
            LogisticsConstants.DRONE_RANGE_BAND_3,
            1.0,
            false
    );

    private static final RfChipRegistry GLOBAL = createDefault();

    /** @return shared global {@link RfChipRegistry} instance */
    public static RfChipRegistry global() {
        return GLOBAL;
    }

    private final Map<String, RfChipSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, RfChipSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, RfChipSpec> datapack = new LinkedHashMap<>();
    private final Map<String, RfChipSpec> config = new LinkedHashMap<>();
    private final Set<String> datapackDisabled = new LinkedHashSet<>();
    private final Set<String> configDisabled = new LinkedHashSet<>();

    /** Creates an empty RF chip registry. */
    public RfChipRegistry() {
    }

    /** @return registry pre-seeded with Tier I–III RF chips */
    public static RfChipRegistry createDefault() {
        RfChipRegistry registry = new RfChipRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /** Populates Tier I, II, and III built-in RF chips. */
    public synchronized void registerBuiltInDefaults() {
        builtIn.put(BUILTIN_TIER_1.chipId(), BUILTIN_TIER_1);
        builtIn.put(BUILTIN_TIER_2.chipId(), BUILTIN_TIER_2);
        builtIn.put(BUILTIN_TIER_3.chipId(), BUILTIN_TIER_3);
    }

    /** Registers a chip spec in the {@link RegistrationLayer#SPI_API} layer. */
    public void register(RfChipSpec spec) {
        register(RegistrationLayer.SPI_API, spec);
    }

    /** Registers a chip spec in the {@link RegistrationLayer#DATAPACK} layer. */
    public void registerDatapack(RfChipSpec spec) {
        register(RegistrationLayer.DATAPACK, spec);
    }

    /** Registers a chip spec in the {@link RegistrationLayer#CONFIG} layer. */
    public void registerConfig(RfChipSpec spec) {
        register(RegistrationLayer.CONFIG, spec);
    }

    /** Registers a chip spec into an explicit precedence layer. */
    public synchronized void register(RegistrationLayer layer, RfChipSpec spec) {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(spec, "spec");
        switch (layer) {
            case BUILT_IN -> RegistrationScope.put(this, builtIn, spec.chipId(), spec);
            case SPI_API -> RegistrationScope.put(this, spiAndApi, spec.chipId(), spec);
            case DATAPACK -> {
                RegistrationScope.membership(this, datapackDisabled, spec.chipId(), false);
                RegistrationScope.put(this, datapack, spec.chipId(), spec);
            }
            case CONFIG -> {
                RegistrationScope.membership(this, configDisabled, spec.chipId(), false);
                RegistrationScope.put(this, config, spec.chipId(), spec);
            }
        }
    }

    /** Removes a chip spec from the {@link RegistrationLayer#SPI_API} layer. */
    public synchronized boolean unregister(String chipId) {
        String norm = normalize(chipId);
        return !norm.isEmpty() && spiAndApi.remove(norm) != null;
    }

    /** Disables a chip ID in a reloadable layer. */
    public synchronized void disable(RegistrationLayer layer, String chipId) {
        Objects.requireNonNull(layer, "layer");
        String norm = normalize(chipId);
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

    /** Looks up an active chip spec by canonical {@code chipId}. */
    public synchronized Optional<RfChipSpec> get(String chipId) {
        String norm = normalize(chipId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(norm));
    }

    /** Looks up an active chip spec by qualified {@code itemId}. */
    public synchronized Optional<RfChipSpec> findByItemId(String itemId) {
        String norm = normalize(itemId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        for (RfChipSpec spec : effectiveMap().values()) {
            if (spec.itemId().equals(norm)) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves an active {@link RfChipSpec} from a legacy {@link RfChipTier}.
     * Returns empty for {@code null} or {@link RfChipTier#NONE}.
     *
     * @param tier legacy RF chip tier
     * @return matching active chip spec, or empty
     */
    public synchronized Optional<RfChipSpec> fromTier(RfChipTier tier) {
        if (tier == null || !tier.isInstalled()) {
            return Optional.empty();
        }
        Optional<RfChipSpec> active = findByItemId(tier.itemId());
        if (active.isPresent()) {
            return active;
        }
        return switch (tier) {
            case TIER_1 -> Optional.of(BUILTIN_TIER_1);
            case TIER_2 -> Optional.of(BUILTIN_TIER_2);
            case TIER_3 -> Optional.of(BUILTIN_TIER_3);
            case NONE -> Optional.empty();
        };
    }

    /** Returns {@code true} if {@code itemId} matches any active registered RF chip item. */
    public synchronized boolean isRegisteredChipItem(String itemId) {
        return findByItemId(itemId).isPresent();
    }

    /** Returns the winning {@link RegistrationLayer} for {@code chipId}. */
    public synchronized Optional<RegistrationLayer> layerOf(String chipId) {
        String norm = normalize(chipId);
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

    /** Returns all active RF chip specifications. */
    public synchronized List<RfChipSpec> all() {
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

    private Map<String, RfChipSpec> effectiveMap() {
        Map<String, RfChipSpec> merged = new LinkedHashMap<>(builtIn);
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
