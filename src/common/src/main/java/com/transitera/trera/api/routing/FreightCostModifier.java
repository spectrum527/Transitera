package com.transitera.trera.api.routing;

import com.transitera.trera.core.EnergyCost;

/**
 * Pluggable cost transformation stage executed sequentially inside {@link FreightCostPipeline}.
 *
 * <p>Addons may implement this interface to apply weather surcharges, dimension multipliers,
 * eco-chip discounts, guild rebates, or flat adjustments to boat and drone dispatch costs.
 */
public interface FreightCostModifier {

    /**
     * Unique canonical identifier for this modifier (e.g. {@code "trera:config_multiplier"}).
     *
     * @return non-blank modifier ID
     */
    String modifierId();

    /**
     * Deterministic execution priority (lower values execute earlier). Defaults to {@code 100}.
     *
     * @return priority integer
     */
    default int priority() {
        return 100;
    }

    /**
     * Transforms {@code currentCost} for the given dispatch {@code context}.
     * Returning {@code null} leaves {@code currentCost} unchanged.
     *
     * @param context     dispatch cost context
     * @param currentCost running energy cost from earlier pipeline stages
     * @return updated energy cost (or {@code null} to leave unchanged)
     */
    EnergyCost modify(FreightCostContext context, EnergyCost currentCost);
}
