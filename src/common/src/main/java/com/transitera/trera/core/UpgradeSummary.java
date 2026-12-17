package com.transitera.trera.core;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.api.catalog.LogisticsUpgradeRegistry;
import com.transitera.trera.api.catalog.LogisticsUpgradeSpec;
import com.transitera.trera.api.catalog.RfChipSpec;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable summary of all supported Machinera and Transitera machine upgrades installed in a station's
 * 4 machine upgrade slots, along with derived electrical, transfer, redstone, and chunk-loading parameters.
 *
 * @param transformerCount       count of {@code mhera:transformer_upgrade}
 * @param energyStorageCount     count of {@code mhera:energy_storage_upgrade}
 * @param overclockerCount       count of {@code mhera:overclocker_upgrade}
 * @param ejectorCount           count of {@code mhera:ejector_upgrade}
 * @param advancedEjectorCount   count of {@code mhera:advanced_ejector_upgrade}
 * @param pullingCount           count of {@code mhera:pulling_upgrade}
 * @param advancedPullingCount   count of {@code mhera:advanced_pulling_upgrade}
 * @param redstoneInverterCount  count of {@code mhera:redstone_inverter_upgrade}
 * @param dimensionRiftCount     installed dimension rift upgrades
 * @param signalAmplifierCount   installed signal amplifiers
 * @param chunkLoadingCount      count of {@code trera:chunk_loading_upgrade}
 */
public record UpgradeSummary(
        int transformerCount,
        int energyStorageCount,
        int overclockerCount,
        int ejectorCount,
        int advancedEjectorCount,
        int pullingCount,
        int advancedPullingCount,
        int redstoneInverterCount,
        int chunkLoadingCount,
        int dimensionRiftCount,
        int signalAmplifierCount
) {
    /** Retains the constructor used by integrations predating drone upgrades. */
    public UpgradeSummary(int io, int storage, int clock, int eject, int advancedEject, int pull,
                          int advancedPull, int invert, int chunk) {
        this(io, storage, clock, eject, advancedEject, pull, advancedPull, invert, chunk, 0, 0);
    }

    /** Only Cargo Stations can use these modules. */
    public static boolean isDroneUpgrade(String id) {
        return LogisticsConstants.UPGRADE_DIMENSION_RIFT.equals(id)
                || LogisticsConstants.UPGRADE_SIGNAL_AMPLIFIER.equals(id);
    }

    /** Applies station-local RF amplification without altering the registered chip. */
    public RfChipSpec amplify(RfChipSpec chip) {
        return amplify(chip, signalAmplifierCount);
    }

    /** Same-dimension dispatch and freight quotes must use the same range and surcharge. */
    public static RfChipSpec amplify(RfChipSpec chip, int count) {
        int n = Math.max(0, Math.min(LogisticsConstants.MAX_SIGNAL_AMPLIFIERS, count));
        if (chip == null || n == 0) {
            return chip;
        }
        int range = (int) Math.min(RfChipSpec.UNLIMITED_RANGE, (long) chip.maxRange() << n);
        return new RfChipSpec(chip.chipId(), chip.itemId(), chip.tierIndex(), range,
                chip.energyCostMultiplier() * (1 + 0.25 * n), chip.crossDimension(), chip.metadata());
    }


    /** Summary representing a station with no upgrades installed. */
    public static final UpgradeSummary EMPTY = new UpgradeSummary(0, 0, 0, 0, 0, 0, 0, 0, 0);

    /**
     * Compact constructor validating that all upgrade counts are non-negative.
     */
    public UpgradeSummary {
        requireNonNegative(transformerCount, "transformerCount");
        requireNonNegative(energyStorageCount, "energyStorageCount");
        requireNonNegative(overclockerCount, "overclockerCount");
        requireNonNegative(ejectorCount, "ejectorCount");
        requireNonNegative(advancedEjectorCount, "advancedEjectorCount");
        requireNonNegative(pullingCount, "pullingCount");
        requireNonNegative(advancedPullingCount, "advancedPullingCount");
        requireNonNegative(redstoneInverterCount, "redstoneInverterCount");
        requireNonNegative(chunkLoadingCount, "chunkLoadingCount");
        requireNonNegative(dimensionRiftCount, "dimensionRiftCount");
        requireNonNegative(signalAmplifierCount, "signalAmplifierCount");
        dimensionRiftCount = Math.min(1, dimensionRiftCount);
        signalAmplifierCount = Math.min(LogisticsConstants.MAX_SIGNAL_AMPLIFIERS, signalAmplifierCount);
    }

    private static void requireNonNegative(int value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be >= 0, got " + value);
        }
    }

    /**
     * Returns whether the given qualified item ID is accepted in station machine upgrade slots,
     * consulting {@link LogisticsUpgradeRegistry} (all 11 built-in upgrades plus any registered
     * SPI/datapack/config addon upgrades).
     *
     * @param itemId qualified item registry ID
     * @return {@code true} if supported
     */
    public static boolean isSupportedUpgrade(String itemId) {
        return TransiteraApi.upgrades().isSupportedUpgrade(itemId);
    }

    /**
     * Returns an unmodifiable set containing all currently supported upgrade item IDs
     * (all 11 built-in upgrades by default, plus any registered custom upgrades).
     *
     * @return set of supported qualified item IDs
     */
    public static Set<String> supportedUpgradeIds() {
        return TransiteraApi.upgrades().supportedItemIds();
    }

    /**
     * Creates a new mutable builder for tallying upgrades from platform item stacks using
     * {@link TransiteraApi#upgrades()}.
     *
     * @return new builder
     */
    public static Builder builder() {
        return new Builder(TransiteraApi.upgrades());
    }

    /**
     * Creates a new mutable builder backed by an explicit {@link LogisticsUpgradeRegistry}.
     *
     * @param registry upgrade registry to consult
     * @return new builder
     */
    public static Builder builder(LogisticsUpgradeRegistry registry) {
        return new Builder(Objects.requireNonNull(registry, "registry"));
    }

    /**
     * Builds an {@link UpgradeSummary} by counting each qualified item ID in {@code itemIds} once.
     * Unknown or {@code null} item IDs are ignored.
     *
     * @param itemIds iterable of qualified item IDs
     * @return computed upgrade summary
     */
    public static UpgradeSummary fromItemIds(Iterable<String> itemIds) {
        Objects.requireNonNull(itemIds, "itemIds");
        Builder builder = builder();
        for (String itemId : itemIds) {
            builder.add(itemId, 1);
        }
        return builder.build();
    }

    /**
     * Builds an {@link UpgradeSummary} from a map of qualified item IDs to stack counts.
     * Unknown, {@code null}, or non-positive entries are ignored.
     *
     * @param itemCounts map of item ID to count
     * @return computed upgrade summary
     */
    public static UpgradeSummary fromItemCounts(Map<String, Integer> itemCounts) {
        Objects.requireNonNull(itemCounts, "itemCounts");
        Builder builder = builder();
        for (Map.Entry<String, Integer> entry : itemCounts.entrySet()) {
            Integer count = entry.getValue();
            if (count != null && count > 0) {
                builder.add(entry.getKey(), count);
            }
        }
        return builder.build();
    }

    /**
     * Returns the maximum FE storage capacity: {@code 57600 + perUpgradeBonus * energyStorageCount}
     * (defaults to {@code 57600 + 40000 * energyStorageCount}).
     *
     * @return maximum FE capacity
     */
    public double maxCapacityFe() {
        return maxCapacityFe(StationType.CARGO_STATION);
    }

    /** Storage capacity including the selected station's own base buffer. */
    public double maxCapacityFe(StationType station) {
        double perUpgrade = activeStorageBonusPerUpgrade(TransiteraApi.upgrades());
        return station.baseCapacityFe() + perUpgrade * energyStorageCount;
    }

    /** Number of effective I/O upgrades. Excess physical items stay installed. */
    public int ioUpgrades() {
        return Math.max(0, Math.min(LogisticsConstants.MAX_IO_UPGRADES, transformerCount));
    }

    /** Combined per-tick throughput across all receiving faces. */
    public int inputFePerTick() {
        return inputFePerTick(StationType.CARGO_STATION);
    }

    /** Effective rate for one direction on a specific station type. */
    public int inputFePerTick(StationType station) {
        return station.ioFePerTick(ioUpgrades());
    }

    /**
     * Returns {@code true} if at least one chunk loading upgrade is installed.
     *
     * @return {@code true} if chunk loading upgrade is present
     */
    public boolean hasChunkLoader() {
        return chunkLoadingCount > 0;
    }

    /**
     * Returns the forced chunk radius when chunk loading is installed ({@code 0} when absent,
     * defaults to {@code 1} for a 3x3 chunk area).
     *
     * @return chunk radius ({@code >= 0})
     */
    public int chunkLoaderRadius() {
        if (!hasChunkLoader()) {
            return 0;
        }
        return TransiteraApi.upgrades()
                .findByItemId(LogisticsConstants.UPGRADE_CHUNK_LOADING)
                .map(LogisticsUpgradeSpec::chunkLoaderRadius)
                .filter(r -> r > 0)
                .orElse(LogisticsConstants.CHUNK_LOADER_RADIUS);
    }

    /**
     * Returns the standby FE/t drain required for active chunk loading (defaults to {@code 8} if
     * installed, {@code 0.0} otherwise; respects {@link LogisticsConfig#chunkLoaderStandbyFePerTick()}
     * and {@link LogisticsUpgradeRegistry} overrides).
     *
     * @return standby drain in FE/t
     */
    public double chunkLoaderStandbyDrainFePerTick() {
        if (!hasChunkLoader()) {
            return 0.0;
        }
        if (TransiteraApi.hasExplicitConfig()) {
            return TransiteraApi.config().chunkLoaderStandbyFePerTick();
        }
        return TransiteraApi.upgrades()
                .findByItemId(LogisticsConstants.UPGRADE_CHUNK_LOADING)
                .map(LogisticsUpgradeSpec::chunkLoaderStandbyDrainFePerTick)
                .orElse((double) LogisticsConstants.CHUNK_LOADER_STANDBY_DRAIN_FE_PER_TICK);
    }

    /**
     * Returns {@code true} if the station should actively hold a chunk-loading ticket given {@code currentFe}.
     *
     * @param currentFe current stored FE
     * @return {@code true} if chunk loader is installed and {@code currentFe >= chunkLoaderStandbyDrainFePerTick()}
     */
    public boolean shouldChunkLoad(double currentFe) {
        return hasChunkLoader() && currentFe >= chunkLoaderStandbyDrainFePerTick();
    }

    /**
     * Returns {@code true} if at least one redstone inverter upgrade is installed.
     *
     * @return {@code true} when redstone logic is inverted
     */
    public boolean invertRedstone() {
        return redstoneInverterCount > 0;
    }

    /**
     * Evaluates whether the station's redstone dispatch condition is currently active.
     *
     * @param redstonePowered raw redstone signal state received by the station block
     * @return {@code !redstonePowered} if inverted, otherwise {@code redstonePowered}
     */
    public boolean isRedstoneTriggered(boolean redstonePowered) {
        return invertRedstone() ? !redstonePowered : redstonePowered;
    }

    /**
     * Returns the item transfer throughput in items per tick: {@code min(64, 4 + perUpgradeBonus * overclockerCount)}
     * (defaults to {@code min(64, 4 + 8 * overclockerCount)}).
     *
     * @return items transferred per tick
     */
    public int transferRatePerTick() {
        int perUpgrade = activeOverclockerTransferBonus(TransiteraApi.upgrades());
        long scaled = (long) LogisticsConstants.BASE_TRANSFER_RATE_PER_TICK
                + (long) perUpgrade * overclockerCount;
        return (int) Math.min(LogisticsConstants.MAX_TRANSFER_RATE_PER_TICK, scaled);
    }

    /**
     * Returns the cruise speed multiplier applied to vehicles dispatched by this station:
     * {@code 1.0 + min(0.40, perUpgradeBonus * overclockerCount)} (defaults to {@code 1.0 + min(0.40, 0.08 * overclockerCount)}).
     *
     * @return speed multiplier in {@code [1.0, 1.4]}
     */
    public double speedMultiplier() {
        double perUpgrade = activeOverclockerSpeedBonus(TransiteraApi.upgrades());
        double bonus = Math.min(
                LogisticsConstants.MAX_OVERCLOCKER_SPEED_BONUS,
                perUpgrade * overclockerCount
        );
        return 1.0 + bonus;
    }

    /**
     * Returns {@code true} if any ejector upgrade (standard or advanced) is installed.
     *
     * @return {@code true} if ejector capability is active
     */
    public boolean hasEjector() {
        return ejectorCount > 0 || advancedEjectorCount > 0;
    }

    /**
     * Returns {@code true} if an advanced ejector upgrade is installed.
     *
     * @return {@code true} if advanced ejector is present
     */
    public boolean hasAdvancedEjector() {
        return advancedEjectorCount > 0;
    }

    /**
     * Returns {@code true} if any pulling upgrade (standard or advanced) is installed.
     *
     * @return {@code true} if pulling capability is active
     */
    public boolean hasPulling() {
        return pullingCount > 0 || advancedPullingCount > 0;
    }

    /**
     * Returns {@code true} if an advanced pulling upgrade is installed.
     *
     * @return {@code true} if advanced pulling is present
     */
    public boolean hasAdvancedPulling() {
        return advancedPullingCount > 0;
    }

    /**
     * Returns the total number of supported upgrades counted in this summary.
     *
     * @return total upgrade item count
     */
    public int totalUpgradeCount() {
        return transformerCount
                + energyStorageCount
                + overclockerCount
                + ejectorCount
                + advancedEjectorCount
                + pullingCount
                + advancedPullingCount
                + redstoneInverterCount
                + chunkLoadingCount + dimensionRiftCount + signalAmplifierCount;
    }

    /**
     * Lossless evaluation of installed station upgrades preserving exact custom FE capacity,
     * speed/transfer bonuses, chunk-loading radius, standby drain, and installed item counts
     * alongside the backward-compatible {@link UpgradeSummary}.
     */
    public record EvaluatedUpgrades(
            UpgradeSummary summary,
            double maxCapacityFe,
            int ioUpgrades,
            int inputFePerTick,
            int transferRatePerTick,
            double speedMultiplier,
            boolean hasEjector,
            boolean hasAdvancedEjector,
            boolean hasPulling,
            boolean hasAdvancedPulling,
            boolean invertRedstone,
            boolean hasChunkLoader,
            int chunkLoaderRadius,
            double chunkLoaderStandbyDrainFePerTick,
            Map<String, Integer> installedCounts
    ) {
        public EvaluatedUpgrades {
            Objects.requireNonNull(summary, "summary");
            installedCounts = installedCounts == null || installedCounts.isEmpty()
                    ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(installedCounts));
        }

        /** Returns {@code true} if the station should actively hold a chunk-loading ticket given {@code currentFe}. */
        public boolean shouldChunkLoad(double currentFe) {
            return hasChunkLoader && currentFe >= chunkLoaderStandbyDrainFePerTick;
        }
    }

    /**
     * Evaluates installed station upgrades losslessly using {@link TransiteraApi#upgrades()} and
     * {@link TransiteraApi#config()}.
     *
     * @param itemCounts map of qualified item IDs to stack counts
     * @return lossless {@link EvaluatedUpgrades}
     */
    public static EvaluatedUpgrades evaluate(Map<String, Integer> itemCounts) {
        return evaluate(itemCounts, StationType.CARGO_STATION);
    }

    /** Evaluates the installed modules against the physical station's electrical ratings. */
    public static EvaluatedUpgrades evaluate(Map<String, Integer> itemCounts, StationType station) {
        return evaluate(itemCounts, TransiteraApi.upgrades(), TransiteraApi.config(),
                TransiteraApi.hasExplicitConfig(), station);
    }

    /**
     * Evaluates installed station upgrades losslessly against an explicit registry and config.
     *
     * @param itemCounts map of qualified item IDs to stack counts
     * @param registry   upgrade registry
     * @param config     active logistics configuration
     * @return lossless {@link EvaluatedUpgrades}
     */
    public static EvaluatedUpgrades evaluate(
            Map<String, Integer> itemCounts,
            LogisticsUpgradeRegistry registry,
            LogisticsConfig config
    ) {
        return evaluate(itemCounts, registry, config, config != null && !config.equals(LogisticsConfig.DEFAULT),
                StationType.CARGO_STATION);
    }

    private static EvaluatedUpgrades evaluate(
            Map<String, Integer> itemCounts,
            LogisticsUpgradeRegistry registry,
            LogisticsConfig config,
            boolean explicitConfig,
            StationType station
    ) {
        Objects.requireNonNull(itemCounts, "itemCounts");
        Objects.requireNonNull(registry, "registry");
        LogisticsConfig effectiveConfig = config == null ? LogisticsConfig.DEFAULT : config;

        Builder summaryBuilder = new Builder(registry);
        Map<String, Integer> installed = new LinkedHashMap<>();

        int extraIoUpgrades = 0;
        double extraStorageFe = 0.0;
        long extraTransferRate = 0L;
        double extraSpeedBonus = 0.0;
        boolean hasEjector = false;
        boolean hasAdvEjector = false;
        boolean hasPulling = false;
        boolean hasAdvPulling = false;
        boolean invertRedstone = false;
        boolean hasChunkLoader = false;
        int maxChunkRadius = 0;
        double chunkStandbyDrain = 0.0;
        boolean sawCustomChunkLoaderDrain = false;

        for (Map.Entry<String, Integer> entry : itemCounts.entrySet()) {
            String itemId = entry.getKey();
            Integer rawCount = entry.getValue();
            if (itemId == null || rawCount == null || rawCount <= 0) {
                continue;
            }
            Optional<LogisticsUpgradeSpec> specOpt = registry.findByItemId(itemId);
            if (specOpt.isEmpty()) {
                continue;
            }
            LogisticsUpgradeSpec spec = specOpt.get();
            int effectiveCount = Math.min(rawCount, spec.maxStack());
            summaryBuilder.add(itemId, effectiveCount);
            installed.merge(spec.itemId(), effectiveCount, Integer::sum);

            extraIoUpgrades = (int) Math.min(LogisticsConstants.MAX_IO_UPGRADES,
                    extraIoUpgrades + (long) spec.ioUpgrades() * effectiveCount);
            extraStorageFe += spec.energyStorageBonusFe() * effectiveCount;
            extraTransferRate += (long) spec.transferRateBonusPerTick() * effectiveCount;
            extraSpeedBonus += spec.speedBonus() * effectiveCount;
            if (spec.ejector()) {
                hasEjector = true;
            }
            if (spec.advancedEjector()) {
                hasEjector = true;
                hasAdvEjector = true;
            }
            if (spec.pulling()) {
                hasPulling = true;
            }
            if (spec.advancedPulling()) {
                hasPulling = true;
                hasAdvPulling = true;
            }
            if (spec.redstoneInverter()) {
                invertRedstone = true;
            }
            if (spec.isChunkLoader()) {
                hasChunkLoader = true;
                maxChunkRadius = Math.max(maxChunkRadius, Math.max(1, spec.chunkLoaderRadius()));
                if (!LogisticsConstants.UPGRADE_CHUNK_LOADING.equals(spec.itemId())) {
                    sawCustomChunkLoaderDrain = true;
                }
                chunkStandbyDrain = Math.max(chunkStandbyDrain, spec.chunkLoaderStandbyDrainFePerTick());
            }
        }

        double maxCap = station.baseCapacityFe() + extraStorageFe;
        int ioCount = extraIoUpgrades;
        int inputLimit = station.ioFePerTick(ioCount);
        int transferRate = (int) Math.min(
                LogisticsConstants.MAX_TRANSFER_RATE_PER_TICK,
                LogisticsConstants.BASE_TRANSFER_RATE_PER_TICK + extraTransferRate
        );
        double speedMult = 1.0 + Math.min(LogisticsConstants.MAX_OVERCLOCKER_SPEED_BONUS, extraSpeedBonus);

        double finalChunkDrain = 0.0;
        if (hasChunkLoader) {
            if (explicitConfig && !sawCustomChunkLoaderDrain) {
                finalChunkDrain = effectiveConfig.chunkLoaderStandbyFePerTick();
            } else {
                finalChunkDrain = chunkStandbyDrain;
            }
        }

        return new EvaluatedUpgrades(
                summaryBuilder.build(),
                maxCap,
                ioCount,
                inputLimit,
                transferRate,
                speedMult,
                hasEjector,
                hasAdvEjector,
                hasPulling,
                hasAdvPulling,
                invertRedstone,
                hasChunkLoader,
                maxChunkRadius,
                finalChunkDrain,
                installed
        );
    }

    private static double activeStorageBonusPerUpgrade(LogisticsUpgradeRegistry registry) {
        return registry.findByItemId(LogisticsConstants.UPGRADE_ENERGY_STORAGE)
                .map(LogisticsUpgradeSpec::energyStorageBonusFe)
                .filter(v -> v > 0.0)
                .orElse((double) LogisticsConstants.ENERGY_STORAGE_BONUS_FE);
    }

    private static int activeOverclockerTransferBonus(LogisticsUpgradeRegistry registry) {
        return registry.findByItemId(LogisticsConstants.UPGRADE_OVERCLOCKER)
                .map(LogisticsUpgradeSpec::transferRateBonusPerTick)
                .filter(v -> v > 0)
                .orElse(LogisticsConstants.OVERCLOCKER_TRANSFER_BONUS_PER_TICK);
    }

    private static double activeOverclockerSpeedBonus(LogisticsUpgradeRegistry registry) {
        return registry.findByItemId(LogisticsConstants.UPGRADE_OVERCLOCKER)
                .map(LogisticsUpgradeSpec::speedBonus)
                .filter(v -> v > 0.0)
                .orElse(LogisticsConstants.OVERCLOCKER_SPEED_BONUS_PER_UPGRADE);
    }

    /**
     * Mutable builder for accumulating upgrade item IDs and stack counts into an {@link UpgradeSummary}.
     */
    public static final class Builder {
        private final LogisticsUpgradeRegistry registry;
        private int transformerCount;
        private int energyStorageCount;
        private int overclockerCount;
        private int ejectorCount;
        private int advancedEjectorCount;
        private int pullingCount;
        private int advancedPullingCount;
        private int redstoneInverterCount;
        private int chunkLoadingCount;
        private int dimensionRiftCount;
        private int signalAmplifierCount;

        private Builder(LogisticsUpgradeRegistry registry) {
            this.registry = registry;
        }

        /**
         * Adds {@code count} items of {@code itemId} if {@code itemId} is registered in the active
         * {@link LogisticsUpgradeRegistry} and {@code count > 0}.
         *
         * @param itemId qualified item registry ID
         * @param count  stack size to add
         * @return this builder
         */
        public Builder add(String itemId, int count) {
            if (itemId == null || count <= 0) {
                return this;
            }
            Optional<LogisticsUpgradeSpec> specOpt = registry.findByItemId(itemId);
            if (specOpt.isEmpty()) {
                return this;
            }
            LogisticsUpgradeSpec spec = specOpt.get();
            String normId = spec.itemId();

            // Built-in upgrades map 1-to-1 onto their canonical counters so exact item counts are preserved.
            switch (normId) {
                case LogisticsConstants.UPGRADE_TRANSFORMER -> {
                    transformerCount += Math.max(1, spec.ioUpgrades()) * count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_ENERGY_STORAGE -> {
                    energyStorageCount += count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_OVERCLOCKER -> {
                    overclockerCount += count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_EJECTOR -> {
                    ejectorCount += count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_ADVANCED_EJECTOR -> {
                    advancedEjectorCount += count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_PULLING -> {
                    pullingCount += count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_ADVANCED_PULLING -> {
                    advancedPullingCount += count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_REDSTONE_INVERTER -> {
                    redstoneInverterCount += count;
                    return this;
                }
                case LogisticsConstants.UPGRADE_DIMENSION_RIFT -> {
                    dimensionRiftCount = 1;
                    return this;
                }
                case LogisticsConstants.UPGRADE_SIGNAL_AMPLIFIER -> {
                    signalAmplifierCount = (int) Math.min(LogisticsConstants.MAX_SIGNAL_AMPLIFIERS,
                            signalAmplifierCount + (long) count);
                    return this;
                }
                case LogisticsConstants.UPGRADE_CHUNK_LOADING -> {
                    chunkLoadingCount += count;
                    return this;
                }
                default -> {
                    // Custom addon upgrade: translate every configured capability role into summary counters.
                }
            }

            if (spec.ioUpgrades() > 0) {
                transformerCount += spec.ioUpgrades() * count;
            }
            if (spec.energyStorageBonusFe() > 0.0) {
                double unit = activeStorageBonusPerUpgrade(registry);
                int units = Math.max(1, (int) Math.round((spec.energyStorageBonusFe() / unit) * count));
                energyStorageCount += units;
            }
            if (spec.transferRateBonusPerTick() > 0 || spec.speedBonus() > 0.0) {
                int transferUnits = spec.transferRateBonusPerTick() > 0
                        ? (int) Math.round(
                                (spec.transferRateBonusPerTick()
                                        / (double) activeOverclockerTransferBonus(registry)) * count)
                        : 0;
                int speedUnits = spec.speedBonus() > 0.0
                        ? (int) Math.round((spec.speedBonus() / activeOverclockerSpeedBonus(registry)) * count)
                        : 0;
                overclockerCount += Math.max(1, Math.max(transferUnits, speedUnits));
            }
            if (spec.advancedEjector()) {
                advancedEjectorCount += count;
            } else if (spec.ejector()) {
                ejectorCount += count;
            }
            if (spec.advancedPulling()) {
                advancedPullingCount += count;
            } else if (spec.pulling()) {
                pullingCount += count;
            }
            if (spec.redstoneInverter()) {
                redstoneInverterCount += count;
            }
            if (spec.isChunkLoader()) {
                chunkLoadingCount += count;
            }
            return this;
        }

        /**
         * Builds the immutable {@link UpgradeSummary}.
         *
         * @return immutable upgrade summary
         */
        public UpgradeSummary build() {
            return new UpgradeSummary(
                    transformerCount,
                    energyStorageCount,
                    overclockerCount,
                    ejectorCount,
                    advancedEjectorCount,
                    pullingCount,
                    advancedPullingCount,
                    redstoneInverterCount,
                    chunkLoadingCount,
                    dimensionRiftCount,
                    signalAmplifierCount
            );
        }
    }
}
