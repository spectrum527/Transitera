package com.transitera.trera.core;

import com.transitera.trera.api.TransiteraApi;

/** Exact FE arithmetic for terminals, dispatch and station input. */
public final class EnergyUnits {
    private EnergyUnits() {}

    /** Rates supplied by extensions must be finite and representable. */
    public static long wholeFe(double value) {
        if (!Double.isFinite(value) || value < 0 || value >= 0x1p63) {
            throw new IllegalArgumentException("Invalid FE amount " + value);
        }
        return (long) Math.ceil(value);
    }

    /** Only old platform capability query results saturate to 32 bits. */
    public static int display(long fe) {
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, fe));
    }

    /** Non-negative integer transfer constrained by room, request and this tick's allowance. */
    public static int accepted(long stored, long capacity, int limit, int offered) {
        if (stored < 0 || capacity <= stored || limit <= 0 || offered <= 0) {
            return 0;
        }
        return (int) Math.min(capacity - stored, Math.min(limit, offered));
    }

    /** Only a successful remote dispatch costs terminal energy. */
    public static boolean canAffordTerminalDispatch(double storedFe) {
        return Double.isFinite(storedFe) && storedFe >= wholeFe(TransiteraApi.config().terminalDispatchCostFe());
    }

    /** Called after a successful dispatch, separately from vehicle payment. */
    public static long deductTerminalDispatch(double storedFe) {
        if (!canAffordTerminalDispatch(storedFe)) {
            return 0;
        }
        return (long) storedFe - wholeFe(TransiteraApi.config().terminalDispatchCostFe());
    }
}
