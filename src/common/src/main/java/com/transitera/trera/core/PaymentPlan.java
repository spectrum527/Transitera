package com.transitera.trera.core;

import java.util.Objects;

/**
 * Resolved non-hybrid payment decision produced by {@link EnergyCostCalculator#resolvePayment}.
 * A payment is strictly paid entirely in FE, entirely in single-use batteries, or marked insufficient.
 *
 * @param source           chosen payment source
 * @param feToSpend        FE amount to debit (positive only when {@code source == PaymentSource.FE})
 * @param batteriesToSpend single-use batteries to consume (positive only when {@code source == PaymentSource.BATTERY})
 */
public record PaymentPlan(PaymentSource source, long feToSpend, int batteriesToSpend) {

    /** Singleton plan representing inability to pay from either source. */
    public static final PaymentPlan INSUFFICIENT = new PaymentPlan(PaymentSource.INSUFFICIENT, 0L, 0);

    /**
     * Source selected to settle a dispatch cost.
     */
    public enum PaymentSource {
        /** Pay full cost from internal FE buffer. */
        FE,
        /** Pay full cost using single-use batteries. */
        BATTERY,
        /** Neither source can cover the full cost independently. */
        INSUFFICIENT
    }

    /**
     * Compact constructor enforcing strict non-hybrid invariants.
     */
    public PaymentPlan {
        Objects.requireNonNull(source, "source");
        if (feToSpend < 0L || batteriesToSpend < 0) {
            throw new IllegalArgumentException("Payment amounts must be non-negative");
        }
        if (source == PaymentSource.FE && batteriesToSpend != 0) {
            throw new IllegalArgumentException("FE payment cannot also spend batteries");
        }
        if (source == PaymentSource.BATTERY && feToSpend != 0L) {
            throw new IllegalArgumentException("Battery payment cannot also spend FE");
        }
        if (source == PaymentSource.INSUFFICIENT && (feToSpend != 0L || batteriesToSpend != 0)) {
            throw new IllegalArgumentException("Insufficient payment must spend zero resources");
        }
    }

    /**
     * Creates an FE-only payment plan.
     *
     * @param feToSpend FE to debit
     * @return FE payment plan
     */
    public static PaymentPlan fe(long feToSpend) {
        return new PaymentPlan(PaymentSource.FE, feToSpend, 0);
    }

    /**
     * Creates a single-use-battery-only payment plan.
     *
     * @param batteriesToSpend single-use batteries to consume
     * @return battery payment plan
     */
    public static PaymentPlan battery(int batteriesToSpend) {
        return new PaymentPlan(PaymentSource.BATTERY, 0L, batteriesToSpend);
    }

    /**
     * Returns the {@link #INSUFFICIENT} payment plan.
     *
     * @return insufficient payment plan
     */
    public static PaymentPlan insufficient() {
        return INSUFFICIENT;
    }

    /**
     * Returns {@code true} if the dispatch cost can be paid (either by FE or by batteries).
     *
     * @return {@code true} if payable
     */
    public boolean isPayable() {
        return source != PaymentSource.INSUFFICIENT;
    }

    /**
     * Returns {@code true} if the plan pays using internal FE.
     *
     * @return {@code true} for FE payment
     */
    public boolean isFe() {
        return source == PaymentSource.FE;
    }

    /**
     * Returns {@code true} if the plan pays using single-use batteries.
     *
     * @return {@code true} for battery payment
     */
    public boolean isBattery() {
        return source == PaymentSource.BATTERY;
    }

    /**
     * Returns {@code true} if neither source can cover the cost.
     *
     * @return {@code true} when insufficient
     */
    public boolean isInsufficient() {
        return source == PaymentSource.INSUFFICIENT;
    }
}
