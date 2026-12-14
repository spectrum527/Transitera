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
 * @param chunkLoaderStandbyFePerTick chunk loading upgrade standby drain in FE/t
 * @param commBaseStandbyFePerTick Communication Base Station standby drain in FE/t
 * @param terminalDispatchCostFe Operation Terminal remote dispatch cost in FE
 * @param waterPathfindMaxNodes         maximum A* node expansions for water pathfinding ({@code [256, 1000000]}, default {@code 64000})
 * @param defaultBoatOneWayFe base one-way boat FE cost
 * @param defaultBoatOneWayBatteries    base one-way boat single-use battery cost ({@code [0, 10000]}, default {@code 2})
 * @param droneBand1Fe base standard drone FE cost for distance {@code <= 256}
 * @param droneBand2Fe base standard drone FE cost for {@code 256 < distance <= 512}
 * @param droneBand3Fe base standard drone FE cost for {@code 512 < distance <= 1024}
 * @param allowCustomFluidWaterways     whether custom navigable fluids registered beyond water are enabled (default {@code true})
 * @param enableMoneteraBridge          whether optional Monetera ({@code mnera}) logistics provider bridge is enabled (default {@code true})
 */
public record LogisticsConfig(
        double energyCostMultiplier,
        double speedMultiplier,
        double chunkLoaderStandbyFePerTick,
        double commBaseStandbyFePerTick,
        double terminalDispatchCostFe,
        int waterPathfindMaxNodes,
        double defaultBoatOneWayFe,
        int defaultBoatOneWayBatteries,
        double droneBand1Fe,
        double droneBand2Fe,
        double droneBand3Fe,
        boolean allowCustomFluidWaterways,
        boolean enableMoneteraBridge
) {

    public static final double MIN_ENERGY_COST_MULTIPLIER = 0.0;
    public static final double MAX_ENERGY_COST_MULTIPLIER = 100.0;
    public static final double MIN_SPEED_MULTIPLIER = 0.1;
    public static final double MAX_SPEED_MULTIPLIER = 10.0;
    public static final double MAX_STANDBY_FE_PER_TICK = 40_000.0;
    public static final double MAX_TERMINAL_DISPATCH_COST_FE = 400_000.0;
    public static final int MIN_WATER_PATHFIND_MAX_NODES = 256;
    public static final int MAX_WATER_PATHFIND_MAX_NODES = 1_000_000;
    public static final double MAX_BASE_DISPATCH_FE = 40_000_000.0;
    public static final int MAX_BASE_DISPATCH_BATTERIES = 10_000;

    /** Default configuration matching Transitera's canonical specification constants. */
    public static final LogisticsConfig DEFAULT = new LogisticsConfig(
            1.0,
            1.0,
            LogisticsConstants.CHUNK_LOADER_STANDBY_DRAIN_FE_PER_TICK,
            LogisticsConstants.COMM_BASE_STANDBY_FE_PER_TICK,
            LogisticsConstants.TERMINAL_DISPATCH_COST_FE,
            LogisticsConstants.DEFAULT_WATER_PATHFIND_MAX_NODES,
            LogisticsConstants.BOAT_ONE_WAY_FE,
            LogisticsConstants.BOAT_ONE_WAY_BATTERIES,
            LogisticsConstants.DRONE_BAND_1_FE,
            LogisticsConstants.DRONE_BAND_2_FE,
            LogisticsConstants.DRONE_BAND_3_FE,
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
        chunkLoaderStandbyFePerTick = clampDouble(
                chunkLoaderStandbyFePerTick, 0.0, MAX_STANDBY_FE_PER_TICK,
                LogisticsConstants.CHUNK_LOADER_STANDBY_DRAIN_FE_PER_TICK);
        commBaseStandbyFePerTick = clampDouble(
                commBaseStandbyFePerTick, 0.0, MAX_STANDBY_FE_PER_TICK,
                LogisticsConstants.COMM_BASE_STANDBY_FE_PER_TICK);
        terminalDispatchCostFe = clampDouble(
                terminalDispatchCostFe, 0.0, MAX_TERMINAL_DISPATCH_COST_FE,
                LogisticsConstants.TERMINAL_DISPATCH_COST_FE);
        waterPathfindMaxNodes = clampInt(
                waterPathfindMaxNodes, MIN_WATER_PATHFIND_MAX_NODES, MAX_WATER_PATHFIND_MAX_NODES);
        defaultBoatOneWayFe = clampDouble(
                defaultBoatOneWayFe, 0.0, MAX_BASE_DISPATCH_FE, LogisticsConstants.BOAT_ONE_WAY_FE);
        defaultBoatOneWayBatteries = clampInt(
                defaultBoatOneWayBatteries, 0, MAX_BASE_DISPATCH_BATTERIES);
        droneBand1Fe = clampDouble(
                droneBand1Fe, 0.0, MAX_BASE_DISPATCH_FE, LogisticsConstants.DRONE_BAND_1_FE);
        droneBand2Fe = clampDouble(
                droneBand2Fe, 0.0, MAX_BASE_DISPATCH_FE, LogisticsConstants.DRONE_BAND_2_FE);
        droneBand3Fe = clampDouble(
                droneBand3Fe, 0.0, MAX_BASE_DISPATCH_FE, LogisticsConstants.DRONE_BAND_3_FE);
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
        private double chunkLoaderStandbyFePerTick;
        private double commBaseStandbyFePerTick;
        private double terminalDispatchCostFe;
        private int waterPathfindMaxNodes;
        private double defaultBoatOneWayFe;
        private int defaultBoatOneWayBatteries;
        private double droneBand1Fe;
        private double droneBand2Fe;
        private double droneBand3Fe;
        private boolean allowCustomFluidWaterways;
        private boolean enableMoneteraBridge;

        private Builder(LogisticsConfig source) {
            this.energyCostMultiplier = source.energyCostMultiplier;
            this.speedMultiplier = source.speedMultiplier;
            this.chunkLoaderStandbyFePerTick = source.chunkLoaderStandbyFePerTick;
            this.commBaseStandbyFePerTick = source.commBaseStandbyFePerTick;
            this.terminalDispatchCostFe = source.terminalDispatchCostFe;
            this.waterPathfindMaxNodes = source.waterPathfindMaxNodes;
            this.defaultBoatOneWayFe = source.defaultBoatOneWayFe;
            this.defaultBoatOneWayBatteries = source.defaultBoatOneWayBatteries;
            this.droneBand1Fe = source.droneBand1Fe;
            this.droneBand2Fe = source.droneBand2Fe;
            this.droneBand3Fe = source.droneBand3Fe;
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

        public Builder chunkLoaderStandbyFePerTick(double value) {
            this.chunkLoaderStandbyFePerTick = value;
            return this;
        }

        public Builder commBaseStandbyFePerTick(double value) {
            this.commBaseStandbyFePerTick = value;
            return this;
        }

        public Builder terminalDispatchCostFe(double value) {
            this.terminalDispatchCostFe = value;
            return this;
        }

        public Builder waterPathfindMaxNodes(int value) {
            this.waterPathfindMaxNodes = value;
            return this;
        }

        public Builder defaultBoatOneWayFe(double value) {
            this.defaultBoatOneWayFe = value;
            return this;
        }

        public Builder defaultBoatOneWayBatteries(int value) {
            this.defaultBoatOneWayBatteries = value;
            return this;
        }

        public Builder droneBand1Fe(double value) {
            this.droneBand1Fe = value;
            return this;
        }

        public Builder droneBand2Fe(double value) {
            this.droneBand2Fe = value;
            return this;
        }

        public Builder droneBand3Fe(double value) {
            this.droneBand3Fe = value;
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
                    chunkLoaderStandbyFePerTick,
                    commBaseStandbyFePerTick,
                    terminalDispatchCostFe,
                    waterPathfindMaxNodes,
                    defaultBoatOneWayFe,
                    defaultBoatOneWayBatteries,
                    droneBand1Fe,
                    droneBand2Fe,
                    droneBand3Fe,
                    allowCustomFluidWaterways,
                    enableMoneteraBridge
            );
        }
    }
}
