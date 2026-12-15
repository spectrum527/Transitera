package com.transitera.trera.api.routing;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.core.EnergyCost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Thread-safe, deterministic priority-ordered pipeline transforming base boat and drone
 * {@link EnergyCost} values via built-in and addon-contributed {@link FreightCostModifier}s.
 *
 * <p>Built-in stages:
 * <ol>
 *   <li>{@link #MODIFIER_RF_CHIP} (priority {@value #PRIORITY_RF_CHIP}): applies
 *       {@link RfChipSpec#energyCostMultiplier()} when an RF chip is supplied.</li>
 *   <li>{@link #MODIFIER_CONFIG} (priority {@value #PRIORITY_CONFIG}): applies
 *       {@link com.transitera.trera.api.catalog.LogisticsConfig#energyCostMultiplier()}.</li>
 * </ol>
 * When both multipliers are {@code 1.0} and no addon modifiers are registered, output is
 * bit-for-bit identical to the input {@code baseCost}.
 */
public final class FreightCostPipeline {

    /** Built-in RF chip cost multiplier stage ID. */
    public static final String MODIFIER_RF_CHIP = "trera:rf_chip_multiplier";

    /** Built-in global config energy multiplier stage ID. */
    public static final String MODIFIER_CONFIG = "trera:config_multiplier";

    public static final int PRIORITY_RF_CHIP = 100;
    public static final int PRIORITY_CONFIG = 200;

    private static final Comparator<FreightCostModifier> ORDER = Comparator
            .comparingInt(FreightCostModifier::priority)
            .thenComparing(m -> normalizeId(m.modifierId()));

    private static final FreightCostPipeline GLOBAL = createDefault();

    /** @return shared global {@link FreightCostPipeline} instance */
    public static FreightCostPipeline global() {
        return GLOBAL;
    }

    private final List<FreightCostModifier> modifiers = new ArrayList<>();

    /** Creates an empty cost pipeline without built-in modifiers. */
    public FreightCostPipeline() {
    }

    /** @return cost pipeline pre-seeded with built-in RF chip and config multiplier stages */
    public static FreightCostPipeline createDefault() {
        FreightCostPipeline pipeline = new FreightCostPipeline();
        pipeline.registerBuiltInDefaults();
        return pipeline;
    }

    /** Registers the built-in RF chip discount and global config multiplier modifiers. */
    public synchronized void registerBuiltInDefaults() {
        register(new FreightCostModifier() {
            @Override
            public String modifierId() {
                return MODIFIER_RF_CHIP;
            }

            @Override
            public int priority() {
                return PRIORITY_RF_CHIP;
            }

            @Override
            public EnergyCost modify(FreightCostContext context, EnergyCost currentCost) {
                RfChipSpec chip = context.rfChip();
                if (chip == null || chip.energyCostMultiplier() == 1.0) {
                    return currentCost;
                }
                return scaleCost(currentCost, chip.energyCostMultiplier());
            }
        });

        register(new FreightCostModifier() {
            @Override
            public String modifierId() {
                return MODIFIER_CONFIG;
            }

            @Override
            public int priority() {
                return PRIORITY_CONFIG;
            }

            @Override
            public EnergyCost modify(FreightCostContext context, EnergyCost currentCost) {
                double mult = TransiteraApi.config().energyCostMultiplier();
                if (mult == 1.0) {
                    return currentCost;
                }
                return scaleCost(currentCost, mult);
            }
        });
    }

    /**
     * Registers or replaces a {@link FreightCostModifier} keyed by its normalized {@code modifierId}.
     *
     * @param modifier modifier to register
     */
    public synchronized void register(FreightCostModifier modifier) {
        Objects.requireNonNull(modifier, "modifier");
        String normId = normalizeId(modifier.modifierId());
        if (normId.isEmpty()) {
            throw new IllegalArgumentException("FreightCostModifier.modifierId() must not be blank");
        }
        RegistrationScope.replace(this, modifiers, normId, existing -> normalizeId(existing.modifierId()).equals(normId), modifier, ORDER);
    }

    /**
     * Removes a registered modifier by ID.
     *
     * @param modifierId modifier ID
     * @return {@code true} if removed
     */
    public synchronized boolean unregister(String modifierId) {
        String normId = normalizeId(modifierId);
        if (normId.isEmpty()) {
            return false;
        }
        return modifiers.removeIf(existing -> normalizeId(existing.modifierId()).equals(normId));
    }

    /** Returns an unmodifiable snapshot of all modifiers in execution order. */
    public synchronized List<FreightCostModifier> allModifiers() {
        return Collections.unmodifiableList(new ArrayList<>(modifiers));
    }

    /**
     * Evaluates all registered modifiers sequentially starting from {@code baseCost}.
     *
     * @param context  dispatch cost context
     * @param baseCost initial base energy cost
     * @return final adjusted {@link EnergyCost}
     */
    public EnergyCost evaluate(FreightCostContext context, EnergyCost baseCost) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(baseCost, "baseCost");
        List<FreightCostModifier> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(modifiers);
        }
        EnergyCost current = baseCost;
        for (FreightCostModifier modifier : snapshot) {
            EnergyCost updated = modifier.modify(context, current);
            if (updated != null) {
                current = updated;
            }
        }
        return current;
    }

    /** Clears all modifiers and re-registers built-in defaults. */
    public synchronized void resetToDefaults() {
        modifiers.clear();
        registerBuiltInDefaults();
    }

    /**
     * Scales an {@link EnergyCost} cleanly by a non-negative finite multiplier.
     *
     * @param cost       base cost
     * @param multiplier non-negative finite multiplier
     * @return scaled cost
     */
    public static EnergyCost scaleCost(EnergyCost cost, double multiplier) {
        Objects.requireNonNull(cost, "cost");
        if (!Double.isFinite(multiplier) || multiplier < 0.0) {
            return cost;
        }
        if (multiplier == 1.0) {
            return cost;
        }
        if (multiplier == 0.0) {
            return new EnergyCost(0.0, 0);
        }
        double scaledFe = Math.max(0.0, cost.feCost() * multiplier);
        int scaledBatteries = cost.batteryCost() == 0
                ? 0
                : Math.max(1, (int) Math.ceil(cost.batteryCost() * multiplier - 1e-9));
        return new EnergyCost(scaledFe, scaledBatteries);
    }

    private static String normalizeId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
