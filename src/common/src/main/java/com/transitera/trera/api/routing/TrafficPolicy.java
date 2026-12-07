package com.transitera.trera.api.routing;

import com.transitera.trera.core.TrafficController;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.WaterGrid;

import java.util.Collection;
import java.util.OptionalInt;

/**
 * Pluggable traffic-control policy hooking into {@link TrafficController} to inject custom
 * right-of-way priority rules, regional speed limits, yield zones, or avoidance offsets.
 */
public interface TrafficPolicy {

    /**
     * Unique canonical policy identifier (e.g. {@code "addon:harbor_speed_limit"}).
     *
     * @return non-blank policy ID
     */
    String policyId();

    /**
     * Deterministic evaluation priority (lower runs earlier). Defaults to {@code 100}.
     *
     * @return priority integer
     */
    default int priority() {
        return 100;
    }

    /**
     * Optional custom right-of-way comparator between two conflicting active transits.
     *
     * <p>Follows the same sign convention as {@link java.util.UUID#compareTo(java.util.UUID)} in
     * {@link TrafficController#isLowerPriority}: returning a negative value means {@code self} has
     * LOWER priority than {@code other} and should yield/climb; returning a positive value means
     * {@code self} has HIGHER priority (right of way); returning {@link OptionalInt#empty()}
     * delegates to the next policy or default UUID tie-breaker.
     *
     * @param self  candidate transit being evaluated
     * @param other conflicting active transit
     * @return optional priority comparison result
     */
    default OptionalInt comparePriority(TransitRecord self, TransitRecord other) {
        return OptionalInt.empty();
    }

    /**
     * Adjusts the baseline {@link TrafficController.TrafficDecision} computed for {@code self}.
     * Returning {@code null} leaves {@code baseline} unchanged.
     *
     * @param self        moving transit being evaluated
     * @param allTransits all active transits in the dimension
     * @param waterGrid   optional water grid (nullable)
     * @param baseline    current traffic decision from built-in controller and earlier policies
     * @return adjusted decision (or {@code baseline})
     */
    default TrafficController.TrafficDecision adjust(
            TransitRecord self,
            Collection<TransitRecord> allTransits,
            WaterGrid waterGrid,
            TrafficController.TrafficDecision baseline
    ) {
        return baseline;
    }
}
