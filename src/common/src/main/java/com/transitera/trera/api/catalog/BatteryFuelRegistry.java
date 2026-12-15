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
 * Thread-safe four-layer registry of disposable battery fuels accepted in station battery slots
 * ({@code built-in < SPI/API < datapack < config}).
 *
 * <p>Pre-seeded with {@code mhera:single_use_battery} (1 battery credit / 1500 FE equivalent)
 * and item tag {@code #trera:single_use_batteries}.
 */
public final class BatteryFuelRegistry {

    /** Platform-agnostic predicate checking whether an item belongs to a qualified tag ID. */
    @FunctionalInterface
    public interface TagMatcher {
        /**
         * Returns {@code true} if {@code itemId} is tagged with {@code tagId} (without leading {@code '#'}).
         *
         * @param itemId qualified lowercase item ID
         * @param tagId  qualified lowercase tag ID without {@code '#'}
         * @return {@code true} if item matches tag
         */
        boolean hasTag(String itemId, String tagId);
    }

    /** Built-in Machinera Single-Use Battery (1 credit, 1500 FE equivalent). */
    public static final BatteryFuelSpec BUILTIN_SINGLE_USE_BATTERY = BatteryFuelSpec.forItem(
            LogisticsConstants.SINGLE_USE_BATTERY_ID,
            1,
            BatteryFuelSpec.DEFAULT_SINGLE_BATTERY_FE_EQUIVALENT
    );

    /** Built-in tag entry {@code #trera:single_use_batteries} (1 credit, 1500 FE equivalent). */
    public static final BatteryFuelSpec BUILTIN_SINGLE_USE_BATTERIES_TAG = BatteryFuelSpec.forTag(
            "#" + LogisticsConstants.SINGLE_USE_BATTERIES_TAG,
            1,
            BatteryFuelSpec.DEFAULT_SINGLE_BATTERY_FE_EQUIVALENT
    );

    private static final BatteryFuelRegistry GLOBAL = createDefault();

    /** @return shared global {@link BatteryFuelRegistry} instance */
    public static BatteryFuelRegistry global() {
        return GLOBAL;
    }

    private final Map<String, BatteryFuelSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, BatteryFuelSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, BatteryFuelSpec> datapack = new LinkedHashMap<>();
    private final Map<String, BatteryFuelSpec> config = new LinkedHashMap<>();
    private final Set<String> datapackDisabled = new LinkedHashSet<>();
    private final Set<String> configDisabled = new LinkedHashSet<>();

    /** Creates an empty battery fuel registry. */
    public BatteryFuelRegistry() {
    }

    /** @return registry pre-seeded with built-in single-use battery item and tag */
    public static BatteryFuelRegistry createDefault() {
        BatteryFuelRegistry registry = new BatteryFuelRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /** Populates {@code mhera:single_use_battery} and {@code #trera:single_use_batteries}. */
    public synchronized void registerBuiltInDefaults() {
        builtIn.put(BUILTIN_SINGLE_USE_BATTERY.fuelId(), BUILTIN_SINGLE_USE_BATTERY);
        builtIn.put(BUILTIN_SINGLE_USE_BATTERIES_TAG.fuelId(), BUILTIN_SINGLE_USE_BATTERIES_TAG);
    }

    /** Registers a battery fuel in the {@link RegistrationLayer#SPI_API} layer. */
    public void register(BatteryFuelSpec spec) {
        register(RegistrationLayer.SPI_API, spec);
    }

    /** Registers a battery fuel in the {@link RegistrationLayer#DATAPACK} layer. */
    public void registerDatapack(BatteryFuelSpec spec) {
        register(RegistrationLayer.DATAPACK, spec);
    }

    /** Registers a battery fuel in the {@link RegistrationLayer#CONFIG} layer. */
    public void registerConfig(BatteryFuelSpec spec) {
        register(RegistrationLayer.CONFIG, spec);
    }

    /** Registers a battery fuel into an explicit precedence layer. */
    public synchronized void register(RegistrationLayer layer, BatteryFuelSpec spec) {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(spec, "spec");
        switch (layer) {
            case BUILT_IN -> RegistrationScope.put(this, builtIn, spec.fuelId(), spec);
            case SPI_API -> RegistrationScope.put(this, spiAndApi, spec.fuelId(), spec);
            case DATAPACK -> {
                RegistrationScope.membership(this, datapackDisabled, spec.fuelId(), false);
                RegistrationScope.put(this, datapack, spec.fuelId(), spec);
            }
            case CONFIG -> {
                RegistrationScope.membership(this, configDisabled, spec.fuelId(), false);
                RegistrationScope.put(this, config, spec.fuelId(), spec);
            }
        }
    }

    /** Removes a battery fuel from the {@link RegistrationLayer#SPI_API} layer. */
    public synchronized boolean unregister(String fuelId) {
        String norm = normalize(fuelId);
        return !norm.isEmpty() && spiAndApi.remove(norm) != null;
    }

    /** Disables a fuel ID in a reloadable layer. */
    public synchronized void disable(RegistrationLayer layer, String fuelId) {
        Objects.requireNonNull(layer, "layer");
        String norm = normalize(fuelId);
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

    /** Looks up an active fuel spec by canonical {@code fuelId}. */
    public synchronized Optional<BatteryFuelSpec> get(String fuelId) {
        String norm = normalize(fuelId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(norm));
    }

    /** Looks up an active exact-item fuel spec matching {@code itemId}. */
    public synchronized Optional<BatteryFuelSpec> findByItemId(String itemId) {
        String norm = normalize(itemId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        for (BatteryFuelSpec spec : effectiveMap().values()) {
            if (!spec.isTag() && spec.itemOrTagId().equals(norm)) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the active {@link BatteryFuelSpec} matching {@code itemId}, checking exact item
     * registrations first before evaluating tag-based rules via {@code tagMatcher}.
     *
     * @param itemId     qualified item ID
     * @param tagMatcher optional tag predicate (may be {@code null})
     * @return matching fuel specification, or empty if not a registered battery fuel
     */
    public synchronized Optional<BatteryFuelSpec> findMatching(String itemId, TagMatcher tagMatcher) {
        String norm = normalize(itemId);
        if (norm.isEmpty()) {
            return Optional.empty();
        }
        Map<String, BatteryFuelSpec> active = effectiveMap();
        for (BatteryFuelSpec spec : active.values()) {
            if (!spec.isTag() && spec.itemOrTagId().equals(norm)) {
                return Optional.of(spec);
            }
        }
        if (tagMatcher != null) {
            for (BatteryFuelSpec spec : active.values()) {
                if (spec.isTag() && tagMatcher.hasTag(norm, spec.rawTagId())) {
                    return Optional.of(spec);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the single-use battery credit equivalent of one {@code itemId}, or {@code 0} if unrecognized.
     */
    public synchronized int batteryEquivalentOf(String itemId, TagMatcher tagMatcher) {
        return findMatching(itemId, tagMatcher).map(BatteryFuelSpec::batteryEquivalent).orElse(0);
    }

    /** Returns {@code true} if {@code itemId} is accepted as a disposable battery fuel. */
    public synchronized boolean isBatteryFuel(String itemId, TagMatcher tagMatcher) {
        return findMatching(itemId, tagMatcher).isPresent();
    }

    /** Returns the winning {@link RegistrationLayer} for {@code fuelId}. */
    public synchronized Optional<RegistrationLayer> layerOf(String fuelId) {
        String norm = normalize(fuelId);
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

    /** Returns all active battery fuel specifications. */
    public synchronized List<BatteryFuelSpec> all() {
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

    private Map<String, BatteryFuelSpec> effectiveMap() {
        Map<String, BatteryFuelSpec> merged = new LinkedHashMap<>(builtIn);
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
