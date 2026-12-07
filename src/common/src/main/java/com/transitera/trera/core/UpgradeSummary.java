package com.transitera.trera.core;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.api.catalog.LogisticsUpgradeRegistry;
import com.transitera.trera.api.catalog.LogisticsUpgradeSpec;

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
        int chunkLoadingCount
) {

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
    }

    private static void requireNonNegative(int value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be >= 0, got " + value);
        }
    }

    /**
     * Returns whether the given qualified item ID is accepted in station machine upgrade slots,
     * consulting {@link LogisticsUpgradeRegistry} (all 9 built-in upgrades plus any registered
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
     * (all 9 built-in upgrades by default, plus any registered custom upgrades).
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
     * Returns the maximum EU storage capacity: {@code 14400 + perUpgradeBonus * energyStorageCount}
     * (defaults to {@code 14400 + 10000 * energyStorageCount}).
     *
     * @return maximum EU capacity
     */
    public double maxCapacityEu() {
        double perUpgrade = activeStorageBonusPerUpgrade(TransiteraApi.upgrades());
        return LogisticsConstants.BASE_ENERGY_CAPACITY_EU + perUpgrade * energyStorageCount;
    }

    /**
     * Returns the electrical input voltage tier clamped to {@code [1, 5]} ({@code 1 + transformerCount}).
     *
     * @return voltage tier (1=LV, 2=MV, 3=HV, 4=EV, 5=IV)
     */
    public int inputTier() {
        int rawTier = LogisticsConstants.BASE_INPUT_TIER + transformerCount;
        return Math.max(LogisticsConstants.BASE_INPUT_TIER, Math.min(LogisticsConstants.MAX_INPUT_TIER, rawTier));
    }

    /**
     * Returns the maximum safe EU packet size per tick for the current {@link #inputTier()}:
     * {@code 32 << (2 * (tier - 1))} (32 / 128 / 512 / 2048 / 8192 EU/t).
     *
     * @return packet limit in EU/t
     */
    public int packetLimitEu() {
        return LogisticsConstants.LV_PACKET_LIMIT_EU << (2 * (inputTier() - 1));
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
     * Returns the standby EU/t drain required for active chunk loading (defaults to {@code 2.0} if
     * installed, {@code 0.0} otherwise; respects {@link LogisticsConfig#chunkLoaderStandbyEuPerTick()}
     * and {@link LogisticsUpgradeRegistry} overrides).
     *
     * @return standby drain in EU/t
     */
    public double chunkLoaderStandbyDrainEuPerTick() {
        if (!hasChunkLoader()) {
            return 0.0;
        }
        if (TransiteraApi.hasExplicitConfig()) {
            return TransiteraApi.config().chunkLoaderStandbyEuPerTick();
        }
        return TransiteraApi.upgrades()
                .findByItemId(LogisticsConstants.UPGRADE_CHUNK_LOADING)
                .map(LogisticsUpgradeSpec::chunkLoaderStandbyDrainEuPerTick)
                .orElse(LogisticsConstants.CHUNK_LOADER_STANDBY_DRAIN_EU_PER_TICK);
    }

    /**
     * Returns {@code true} if the station should actively hold a chunk-loading ticket given {@code currentEu}.
     *
     * @param currentEu current stored EU
     * @return {@code true} if chunk loader is installed and {@code currentEu >= chunkLoaderStandbyDrainEuPerTick()}
     */
    public boolean shouldChunkLoad(double currentEu) {
        return hasChunkLoader() && currentEu >= chunkLoaderStandbyDrainEuPerTick();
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
                + chunkLoadingCount;
    }

    /**
     * Lossless evaluation of installed station upgrades preserving exact custom EU capacity,
     * speed/transfer bonuses, chunk-loading radius, standby drain, and installed item counts
     * alongside the backward-compatible {@link UpgradeSummary}.
     */
    public record EvaluatedUpgrades(
            UpgradeSummary summary,
            double maxCapacityEu,
            int inputTier,
            int packetLimitEu,
            int transferRatePerTick,
            double speedMultiplier,
            boolean hasEjector,
            boolean hasAdvancedEjector,
            boolean hasPulling,
            boolean hasAdvancedPulling,
            boolean invertRedstone,
            boolean hasChunkLoader,
            int chunkLoaderRadius,
            double chunkLoaderStandbyDrainEuPerTick,
            Map<String, Integer> installedCounts
    ) {
        public EvaluatedUpgrades {
            Objects.requireNonNull(summary, "summary");
            installedCounts = installedCounts == null || installedCounts.isEmpty()
                    ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(installedCounts));
        }

        /** Returns {@code true} if the station should actively hold a chunk-loading ticket given {@code currentEu}. */
        public boolean shouldChunkLoad(double currentEu) {
            return hasChunkLoader && currentEu >= chunkLoaderStandbyDrainEuPerTick;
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
        return evaluate(itemCounts, TransiteraApi.upgrades(), TransiteraApi.config(), TransiteraApi.hasExplicitConfig());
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
        return evaluate(itemCounts, registry, config, config != null && !config.equals(LogisticsConfig.DEFAULT));
    }

    private static EvaluatedUpgrades evaluate(
            Map<String, Integer> itemCounts,
            LogisticsUpgradeRegistry registry,
            LogisticsConfig config,
            boolean explicitConfig
    ) {
        Objects.requireNonNull(itemCounts, "itemCounts");
        Objects.requireNonNull(registry, "registry");
        LogisticsConfig effectiveConfig = config == null ? LogisticsConfig.DEFAULT : config;

        Builder summaryBuilder = new Builder(registry);
        Map<String, Integer> installed = new LinkedHashMap<>();

        int extraTransformerTiers = 0;
        double extraStorageEu = 0.0;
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

            extraTransformerTiers += spec.transformerTiers() * effectiveCount;
            extraStorageEu += spec.energyStorageBonusEu() * effectiveCount;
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
                chunkStandbyDrain = Math.max(chunkStandbyDrain, spec.chunkLoaderStandbyDrainEuPerTick());
            }
        }

        double maxCap = LogisticsConstants.BASE_ENERGY_CAPACITY_EU + extraStorageEu;
        int tier = Math.max(
                LogisticsConstants.BASE_INPUT_TIER,
                Math.min(LogisticsConstants.MAX_INPUT_TIER, LogisticsConstants.BASE_INPUT_TIER + extraTransformerTiers)
        );
        int packetLimit = LogisticsConstants.LV_PACKET_LIMIT_EU << (2 * (tier - 1));
        int transferRate = (int) Math.min(
                LogisticsConstants.MAX_TRANSFER_RATE_PER_TICK,
                LogisticsConstants.BASE_TRANSFER_RATE_PER_TICK + extraTransferRate
        );
        double speedMult = 1.0 + Math.min(LogisticsConstants.MAX_OVERCLOCKER_SPEED_BONUS, extraSpeedBonus);

        double finalChunkDrain = 0.0;
        if (hasChunkLoader) {
            if (explicitConfig && !sawCustomChunkLoaderDrain) {
                finalChunkDrain = effectiveConfig.chunkLoaderStandbyEuPerTick();
            } else {
                finalChunkDrain = chunkStandbyDrain;
            }
        }

        return new EvaluatedUpgrades(
                summaryBuilder.build(),
                maxCap,
                tier,
                packetLimit,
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
                .map(LogisticsUpgradeSpec::energyStorageBonusEu)
                .filter(v -> v > 0.0)
                .orElse(LogisticsConstants.ENERGY_STORAGE_BONUS_EU);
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

            // Built-in 9 upgrades map 1-to-1 onto their canonical counters so exact item counts are preserved.
            switch (normId) {
                case LogisticsConstants.UPGRADE_TRANSFORMER -> {
                    transformerCount += Math.max(1, spec.transformerTiers()) * count;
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
                case LogisticsConstants.UPGRADE_CHUNK_LOADING -> {
                    chunkLoadingCount += count;
                    return this;
                }
                default -> {
                    // Custom addon upgrade: translate every configured capability role into summary counters.
                }
            }

            if (spec.transformerTiers() > 0) {
                transformerCount += spec.transformerTiers() * count;
            }
            if (spec.energyStorageBonusEu() > 0.0) {
                double unit = activeStorageBonusPerUpgrade(registry);
                int units = Math.max(1, (int) Math.round((spec.energyStorageBonusEu() / unit) * count));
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
                    chunkLoadingCount
            );
        }
    }
}
