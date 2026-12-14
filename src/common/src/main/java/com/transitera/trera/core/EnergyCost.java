package com.transitera.trera.core;

/**
 * Required dispatch cost expressed as two mutually exclusive payment alternatives:
 * either {@code feCost} FE from the station's internal buffer or {@code batteryCost}
 * single-use batteries ({@code mhera:single_use_battery}).
 *
 * @param feCost      FE required when paying with FE
 * @param batteryCost single-use batteries required when paying with batteries
 */
public record EnergyCost(long feCost, int batteryCost) {
    /** Fractional quoted FE are rounded up once. Reject non-finite or overflowing quotes. */
    public EnergyCost(double feCost, int batteryCost) {
        this(EnergyUnits.wholeFe(feCost), batteryCost);
    }

    /**
     * Compact constructor validating non-negative costs.
     */
    public EnergyCost {
        if (feCost < 0) {
            throw new IllegalArgumentException("feCost must be finite and >= 0, got " + feCost);
        }
        if (batteryCost < 0) {
            throw new IllegalArgumentException("batteryCost must be >= 0, got " + batteryCost);
        }
    }
}
