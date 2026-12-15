package com.transitera.trera.api.routing;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.api.TransiteraApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Thread-safe four-layer registry of navigable waterway fluid IDs, fluid tags, and custom
 * {@link NavigableFluidPolicy} predicates.
 *
 * <p>Pre-seeded with vanilla water ({@code minecraft:water}, {@code minecraft:flowing_water},
 * {@code #minecraft:water}). Additional fluids registered by SPI, datapacks, or config are honored
 * whenever {@link com.transitera.trera.api.catalog.LogisticsConfig#allowCustomFluidWaterways()} is
 * {@code true}.
 */
public final class NavigableFluidRegistry {

    /** Platform-agnostic predicate checking whether a fluid belongs to a qualified fluid tag. */
    @FunctionalInterface
    public interface FluidTagMatcher {
        /**
         * Returns {@code true} if {@code fluidId} belongs to {@code tagId} (without leading {@code '#'}).
         */
        boolean hasFluidTag(String fluidId, String tagId);
    }

    public static final String WATER_ID = "minecraft:water";
    public static final String FLOWING_WATER_ID = "minecraft:flowing_water";
    public static final String WATER_TAG = "#minecraft:water";

    private static final Comparator<NavigableFluidPolicy> POLICY_ORDER = Comparator
            .comparingInt(NavigableFluidPolicy::priority)
            .thenComparing(p -> normalize(p.policyId()));

    private static final NavigableFluidRegistry GLOBAL = createDefault();

    /** @return shared global {@link NavigableFluidRegistry} instance */
    public static NavigableFluidRegistry global() {
        return GLOBAL;
    }

    private final Set<String> builtInFluids = new LinkedHashSet<>();
    private final Set<String> spiAndApiFluids = new LinkedHashSet<>();
    private final Set<String> datapackFluids = new LinkedHashSet<>();
    private final Set<String> configFluids = new LinkedHashSet<>();
    private final Set<String> datapackDisabled = new LinkedHashSet<>();
    private final Set<String> configDisabled = new LinkedHashSet<>();
    private final List<NavigableFluidPolicy> policies = new ArrayList<>();

    /** Creates an empty navigable fluid registry. */
    public NavigableFluidRegistry() {
    }

    /** @return registry pre-seeded with vanilla water IDs and tag */
    public static NavigableFluidRegistry createDefault() {
        NavigableFluidRegistry registry = new NavigableFluidRegistry();
        registry.registerBuiltInDefaults();
        return registry;
    }

    /** Populates built-in vanilla water entries. */
    public synchronized void registerBuiltInDefaults() {
        builtInFluids.add(WATER_ID);
        builtInFluids.add(FLOWING_WATER_ID);
        builtInFluids.add(WATER_TAG);
    }

    /** Registers a fluid ID or {@code #fluid_tag} in the {@link RegistrationLayer#SPI_API} layer. */
    public void registerFluid(String fluidOrTagId) {
        registerFluid(RegistrationLayer.SPI_API, fluidOrTagId);
    }

    /** Registers a fluid ID or {@code #fluid_tag} in the {@link RegistrationLayer#DATAPACK} layer. */
    public void registerDatapackFluid(String fluidOrTagId) {
        registerFluid(RegistrationLayer.DATAPACK, fluidOrTagId);
    }

    /** Registers a fluid ID or {@code #fluid_tag} in the {@link RegistrationLayer#CONFIG} layer. */
    public void registerConfigFluid(String fluidOrTagId) {
        registerFluid(RegistrationLayer.CONFIG, fluidOrTagId);
    }

    /** Registers a fluid ID or {@code #fluid_tag} into an explicit precedence layer. */
    public synchronized void registerFluid(RegistrationLayer layer, String fluidOrTagId) {
        Objects.requireNonNull(layer, "layer");
        String norm = normalize(fluidOrTagId);
        if (norm.isEmpty()) {
            throw new IllegalArgumentException("fluidOrTagId must not be blank");
        }
        switch (layer) {
            case BUILT_IN -> RegistrationScope.membership(this, builtInFluids, norm, true);
            case SPI_API -> RegistrationScope.membership(this, spiAndApiFluids, norm, true);
            case DATAPACK -> {
                RegistrationScope.membership(this, datapackDisabled, norm, false);
                RegistrationScope.membership(this, datapackFluids, norm, true);
            }
            case CONFIG -> {
                RegistrationScope.membership(this, configDisabled, norm, false);
                RegistrationScope.membership(this, configFluids, norm, true);
            }
        }
    }

    /** Unregisters a fluid ID or tag from the {@link RegistrationLayer#SPI_API} layer. */
    public synchronized boolean unregisterFluid(String fluidOrTagId) {
        String norm = normalize(fluidOrTagId);
        return !norm.isEmpty() && RegistrationScope.membership(this, spiAndApiFluids, norm, false);
    }

    /** Disables a fluid ID or tag in a reloadable layer. */
    public synchronized void disableFluid(RegistrationLayer layer, String fluidOrTagId) {
        Objects.requireNonNull(layer, "layer");
        String norm = normalize(fluidOrTagId);
        if (norm.isEmpty()) {
            return;
        }
        if (layer == RegistrationLayer.DATAPACK) {
            RegistrationScope.membership(this, datapackFluids, norm, false);
            RegistrationScope.membership(this, datapackDisabled, norm, true);
        } else if (layer == RegistrationLayer.CONFIG) {
            RegistrationScope.membership(this, configFluids, norm, false);
            RegistrationScope.membership(this, configDisabled, norm, true);
        } else {
            throw new IllegalArgumentException("Only DATAPACK or CONFIG layers may disable entries, got " + layer);
        }
    }

    /** Registers or replaces a custom {@link NavigableFluidPolicy} keyed by its normalized {@code policyId}. */
    public synchronized void registerPolicy(NavigableFluidPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        String normId = normalize(policy.policyId());
        if (normId.isEmpty()) {
            throw new IllegalArgumentException("NavigableFluidPolicy.policyId() must not be blank");
        }
        RegistrationScope.replace(this, policies, normId, existing -> normalize(existing.policyId()).equals(normId), policy, POLICY_ORDER);
    }

    /** Removes a custom {@link NavigableFluidPolicy} by ID. */
    public synchronized boolean unregisterPolicy(String policyId) {
        String normId = normalize(policyId);
        if (normId.isEmpty()) {
            return false;
        }
        return policies.removeIf(existing -> normalize(existing.policyId()).equals(normId));
    }

    /** Returns an unmodifiable snapshot of all registered custom fluid policies. */
    public synchronized List<NavigableFluidPolicy> allPolicies() {
        return Collections.unmodifiableList(new ArrayList<>(policies));
    }

    /** Returns an unmodifiable snapshot of all active navigable fluid IDs and {@code #tag} specs. */
    public synchronized Set<String> registeredFluids() {
        return Collections.unmodifiableSet(effectiveFluids(TransiteraApi.config().allowCustomFluidWaterways()));
    }

    /** Checks navigability for a fluid ID without tag or vehicle filtering. */
    public boolean isNavigable(String fluidId) {
        return isNavigable(fluidId, "", "", null);
    }

    /** Checks navigability for a fluid ID and specific vehicle without tag matching. */
    public boolean isNavigable(String fluidId, String vehicleId) {
        return isNavigable(fluidId, vehicleId, "", null);
    }

    /**
     * Checks whether {@code fluidId} is navigable for {@code vehicleId} in {@code dimensionId},
     * consulting built-in water, registered custom fluid IDs/tags, and custom {@link NavigableFluidPolicy}s.
     */
    public boolean isNavigable(
            String fluidId,
            String vehicleId,
            String dimensionId,
            FluidTagMatcher tagMatcher
    ) {
        String normFluid = normalize(fluidId);
        if (normFluid.isEmpty()) {
            return false;
        }
        String normVehicle = normalize(vehicleId);
        String normDim = dimensionId == null ? "" : dimensionId.trim();
        boolean allowCustom = TransiteraApi.config().allowCustomFluidWaterways();

        Set<String> activeFluids;
        List<NavigableFluidPolicy> policySnapshot;
        synchronized (this) {
            activeFluids = effectiveFluids(allowCustom);
            policySnapshot = allowCustom ? new ArrayList<>(policies) : List.of();
        }

        if (activeFluids.contains(normFluid)) {
            return true;
        }
        if (tagMatcher != null) {
            for (String entry : activeFluids) {
                if (entry.startsWith("#") && tagMatcher.hasFluidTag(normFluid, entry.substring(1))) {
                    return true;
                }
            }
        }
        for (NavigableFluidPolicy policy : policySnapshot) {
            if (policy.isNavigable(normFluid, normVehicle, normDim)) {
                return true;
            }
        }
        return false;
    }

    /** Clears reloadable datapack and config fluid entries. */
    public synchronized void clearReloadableLayers() {
        datapackFluids.clear();
        configFluids.clear();
        datapackDisabled.clear();
        configDisabled.clear();
    }

    /** Clears all layers and custom policies and restores built-in vanilla water defaults. */
    public synchronized void resetToDefaults() {
        builtInFluids.clear();
        spiAndApiFluids.clear();
        datapackFluids.clear();
        configFluids.clear();
        datapackDisabled.clear();
        configDisabled.clear();
        policies.clear();
        registerBuiltInDefaults();
    }

    private Set<String> effectiveFluids(boolean allowCustom) {
        Set<String> merged = new LinkedHashSet<>(builtInFluids);
        if (!allowCustom) {
            return merged;
        }
        merged.addAll(spiAndApiFluids);
        merged.removeAll(datapackDisabled);
        merged.addAll(datapackFluids);
        merged.removeAll(configDisabled);
        merged.addAll(configFluids);
        return merged;
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
