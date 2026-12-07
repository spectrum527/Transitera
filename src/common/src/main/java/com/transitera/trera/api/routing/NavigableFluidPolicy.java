package com.transitera.trera.api.routing;

/**
 * Pluggable predicate determining whether a specific vehicle may navigate a given fluid in a
 * given dimension (for example, allowing a modded lava barge to sail on {@code minecraft:lava}
 * while keeping standard cargo boats restricted to water).
 */
public interface NavigableFluidPolicy {

    /**
     * Unique canonical policy identifier (e.g. {@code "addon:nether_lava_barge"}).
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
     * Returns {@code true} if {@code fluidId} is navigable for {@code vehicleId} in {@code dimensionId}.
     *
     * @param fluidId     qualified lowercase fluid registry ID (e.g. {@code "minecraft:lava"})
     * @param vehicleId   canonical lowercase vehicle ID (nullable/empty for generic waterway checks)
     * @param dimensionId dimension resource key (nullable/empty if unspecified)
     * @return {@code true} if navigable
     */
    boolean isNavigable(String fluidId, String vehicleId, String dimensionId);
}
