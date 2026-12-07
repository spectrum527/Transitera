package com.transitera.trera.api.catalog;

import com.transitera.trera.core.LogisticsConstants;

/**
 * Immutable runtime configuration for Transitera's autonomous logistics network.
 *
 * <p>All numeric parameters are sanitized and clamped to safe operational bounds inside the compact
 * constructor so malformed config files can never produce NaN, infinite, negative, or runaway
 * simulation parameters.
 *
 * @param energyCostMultiplier          global dispatch energy multiplier ({@code [0.0, 100.0]}, default {@code 1.0})
 * @param speedMultiplier               global vehicle cruise speed multiplier ({@code [0.1, 10.0]}, default {@code 1.0})
 * @param chunkLoaderStandbyEuPerTick   chunk loading upgrade standby drain in EU/t ({@code [0.0, 10000.0]}, default {@code 2.0})
 * @param commBaseStandbyEuPerTick      Communication Base Station standby drain in EU/t ({@code [0.0, 10000.0]}, default {@code 2.0})
 * @param terminalDispatchCostEu        Operation Terminal remote dispatch cost in EU ({@code [0.0, 100000.0]}, default {@code 100.0})
 * @param waterPathfindMaxNodes         maximum A* node expansions for water pathfinding ({@code [256, 1000000]}, default {@code 64000})
 * @param defaultBoatOneWayEu           base one-way boat EU cost ({@code [0.0, 10000000.0]}, default {@code 3000.0})
 * @param defaultBoatOneWayBatteries    base one-way boat single-use battery cost ({@code [0, 10000]}, default {@code 2})
 * @param droneBand1Eu                  base standard drone EU cost for distance {@code <= 256} (default {@code 800.0})
 * @param droneBand2Eu                  base standard drone EU cost for {@code 256 < distance <= 512} (default {@code 2000.0})
 * @param droneBand3Eu                  base standard drone EU cost for {@code 512 < distance <= 1024} (default {@code 7000.0})
 * @param allowCustomFluidWaterways     whether custom navigable fluids registered beyond water are enabled (default {@code true})
 * @param enableMoneteraBridge          whether optional Monetera ({@code mnera}) logistics provider bridge is enabled (default {@code true})
 */
public record LogisticsConfig(
        double energyCostMultiplier,
        double speedMultiplier,
        double chunkLoaderStandbyEuPerTick,
        double commBaseStandbyEuPerTick,
        double terminalDispatchCostEu,
        int waterPathfindMaxNodes,
        double defaultBoatOneWayEu,
        int defaultBoatOneWayBatteries,
        double droneBand1Eu,
        double droneBand2Eu,
        double droneBand3Eu,
        boolean allowCustomFluidWaterways,
        boolean enableMoneteraBridge
) {

    public static final double MIN_ENERGY_COST_MULTIPLIER = 0.0;
    public static final double MAX_ENERGY_COST_MULTIPLIER = 100.0;
    public static final double MIN_SPEED_MULTIPLIER = 0.1;
    public static final double MAX_SPEED_MULTIPLIER = 10.0;
    public static final double MAX_STANDBY_EU_PER_TICK = 10_000.0;
    public static final double MAX_TERMINAL_DISPATCH_COST_EU = 100_000.0;
    public static final int MIN_WATER_PATHFIND_MAX_NODES = 256;
    public static final int MAX_WATER_PATHFIND_MAX_NODES = 1_000_000;
    public static final double MAX_BASE_DISPATCH_EU = 10_000_000.0;
    public static final int MAX_BASE_DISPATCH_BATTERIES = 10_000;

    /** Default configuration matching Transitera's canonical specification constants. */
    public static final LogisticsConfig DEFAULT = new LogisticsConfig(
            1.0,
            1.0,
            LogisticsConstants.CHUNK_LOADER_STANDBY_DRAIN_EU_PER_TICK,
            LogisticsConstants.COMM_BASE_STANDBY_EU_PER_TICK,
            LogisticsConstants.TERMINAL_DISPATCH_COST_EU,
            LogisticsConstants.DEFAULT_WATER_PATHFIND_MAX_NODES,
            LogisticsConstants.BOAT_ONE_WAY_EU,
            LogisticsConstants.BOAT_ONE_WAY_BATTERIES,
            LogisticsConstants.DRONE_BAND_1_EU,
            LogisticsConstants.DRONE_BAND_2_EU,
            LogisticsConstants.DRONE_BAND_3_EU,
            true,
            true
    );

    /**
     * Compact constructor applying safe clamping and NaN/Infinity sanitization.
     */
    public LogisticsConfig {
        energyCostMultiplier = clampDouble(
                energyCostMultiplier, MIN_ENERGY_COST_MULTIPLIER, MAX_ENERGY_COST_MULTIPLIER, 1.0);
        speedMultiplier = clampDouble(
                speedMultiplier, MIN_SPEED_MULTIPLIER, MAX_SPEED_MULTIPLIER, 1.0);
        chunkLoaderStandbyEuPerTick = clampDouble(
                chunkLoaderStandbyEuPerTick, 0.0, MAX_STANDBY_EU_PER_TICK,
                LogisticsConstants.CHUNK_LOADER_STANDBY_DRAIN_EU_PER_TICK);
        commBaseStandbyEuPerTick = clampDouble(
                commBaseStandbyEuPerTick, 0.0, MAX_STANDBY_EU_PER_TICK,
                LogisticsConstants.COMM_BASE_STANDBY_EU_PER_TICK);
        terminalDispatchCostEu = clampDouble(
                terminalDispatchCostEu, 0.0, MAX_TERMINAL_DISPATCH_COST_EU,
                LogisticsConstants.TERMINAL_DISPATCH_COST_EU);
        waterPathfindMaxNodes = clampInt(
                waterPathfindMaxNodes, MIN_WATER_PATHFIND_MAX_NODES, MAX_WATER_PATHFIND_MAX_NODES);
        defaultBoatOneWayEu = clampDouble(
                defaultBoatOneWayEu, 0.0, MAX_BASE_DISPATCH_EU, LogisticsConstants.BOAT_ONE_WAY_EU);
        defaultBoatOneWayBatteries = clampInt(
                defaultBoatOneWayBatteries, 0, MAX_BASE_DISPATCH_BATTERIES);
        droneBand1Eu = clampDouble(
                droneBand1Eu, 0.0, MAX_BASE_DISPATCH_EU, LogisticsConstants.DRONE_BAND_1_EU);
        droneBand2Eu = clampDouble(
                droneBand2Eu, 0.0, MAX_BASE_DISPATCH_EU, LogisticsConstants.DRONE_BAND_2_EU);
        droneBand3Eu = clampDouble(
                droneBand3Eu, 0.0, MAX_BASE_DISPATCH_EU, LogisticsConstants.DRONE_BAND_3_EU);
    }

    /** Creates a new {@link Builder} initialized with {@link #DEFAULT} values. */
    public static Builder builder() {
        return DEFAULT.toBuilder();
    }

    /** Creates a new {@link Builder} initialized with this config instance's values. */
    public Builder toBuilder() {
        return new Builder(this);
    }

    private static double clampDouble(double value, double min, double max, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Fluent builder for {@link LogisticsConfig}. */
    public static final class Builder {
        private double energyCostMultiplier;
        private double speedMultiplier;
        private double chunkLoaderStandbyEuPerTick;
        private double commBaseStandbyEuPerTick;
        private double terminalDispatchCostEu;
        private int waterPathfindMaxNodes;
        private double defaultBoatOneWayEu;
        private int defaultBoatOneWayBatteries;
        private double droneBand1Eu;
        private double droneBand2Eu;
        private double droneBand3Eu;
        private boolean allowCustomFluidWaterways;
        private boolean enableMoneteraBridge;

        private Builder(LogisticsConfig source) {
            this.energyCostMultiplier = source.energyCostMultiplier;
            this.speedMultiplier = source.speedMultiplier;
            this.chunkLoaderStandbyEuPerTick = source.chunkLoaderStandbyEuPerTick;
            this.commBaseStandbyEuPerTick = source.commBaseStandbyEuPerTick;
            this.terminalDispatchCostEu = source.terminalDispatchCostEu;
            this.waterPathfindMaxNodes = source.waterPathfindMaxNodes;
            this.defaultBoatOneWayEu = source.defaultBoatOneWayEu;
            this.defaultBoatOneWayBatteries = source.defaultBoatOneWayBatteries;
            this.droneBand1Eu = source.droneBand1Eu;
            this.droneBand2Eu = source.droneBand2Eu;
            this.droneBand3Eu = source.droneBand3Eu;
            this.allowCustomFluidWaterways = source.allowCustomFluidWaterways;
            this.enableMoneteraBridge = source.enableMoneteraBridge;
        }

        public Builder energyCostMultiplier(double value) {
            this.energyCostMultiplier = value;
            return this;
        }

        public Builder speedMultiplier(double value) {
            this.speedMultiplier = value;
            return this;
        }

        public Builder chunkLoaderStandbyEuPerTick(double value) {
            this.chunkLoaderStandbyEuPerTick = value;
            return this;
        }

        public Builder commBaseStandbyEuPerTick(double value) {
            this.commBaseStandbyEuPerTick = value;
            return this;
        }

        public Builder terminalDispatchCostEu(double value) {
            this.terminalDispatchCostEu = value;
            return this;
        }

        public Builder waterPathfindMaxNodes(int value) {
            this.waterPathfindMaxNodes = value;
            return this;
        }

        public Builder defaultBoatOneWayEu(double value) {
            this.defaultBoatOneWayEu = value;
            return this;
        }

        public Builder defaultBoatOneWayBatteries(int value) {
            this.defaultBoatOneWayBatteries = value;
            return this;
        }

        public Builder droneBand1Eu(double value) {
            this.droneBand1Eu = value;
            return this;
        }

        public Builder droneBand2Eu(double value) {
            this.droneBand2Eu = value;
            return this;
        }

        public Builder droneBand3Eu(double value) {
            this.droneBand3Eu = value;
            return this;
        }

        public Builder allowCustomFluidWaterways(boolean value) {
            this.allowCustomFluidWaterways = value;
            return this;
        }

        public Builder enableMoneteraBridge(boolean value) {
            this.enableMoneteraBridge = value;
            return this;
        }

        public LogisticsConfig build() {
            return new LogisticsConfig(
                    energyCostMultiplier,
                    speedMultiplier,
                    chunkLoaderStandbyEuPerTick,
                    commBaseStandbyEuPerTick,
                    terminalDispatchCostEu,
                    waterPathfindMaxNodes,
                    defaultBoatOneWayEu,
                    defaultBoatOneWayBatteries,
                    droneBand1Eu,
                    droneBand2Eu,
                    droneBand3Eu,
                    allowCustomFluidWaterways,
                    enableMoneteraBridge
            );
        }
    }
}
