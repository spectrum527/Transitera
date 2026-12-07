package com.transitera.trera.api.catalog;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable open specification for a machine upgrade accepted by Smart Ports and Cargo Stations.
 *
 * <p>Models built-in Machinera/Transitera upgrades and open addon upgrades (including multi-role
 * upgrades combining e.g. transformer tiers, EU capacity, speed/transfer boosts, or chunk loading).
 *
 * @param upgradeId                        canonical lowercase upgrade ID
 * @param itemId                           qualified item registry ID (or {@code #tag} spec)
 * @param roles                            unmodifiable set of {@link UpgradeRole} flags
 * @param transformerTiers                 voltage tier increase per item ({@code >= 0})
 * @param energyStorageBonusEu             additional EU buffer capacity per item ({@code >= 0})
 * @param transferRateBonusPerTick         additional item transfer throughput per tick per item ({@code >= 0})
 * @param speedBonus                       additive vehicle cruise speed multiplier bonus per item ({@code >= 0})
 * @param ejector                          {@code true} if enables automatic item ejection
 * @param advancedEjector                  {@code true} if enables filtered/advanced item ejection
 * @param pulling                          {@code true} if enables automatic item pulling
 * @param advancedPulling                  {@code true} if enables filtered/advanced item pulling
 * @param redstoneInverter                 {@code true} if inverts station redstone trigger polarity
 * @param chunkLoaderRadius                forced chunk radius ({@code 0} = disabled, {@code 1} = 3x3, {@code 2} = 5x5)
 * @param chunkLoaderStandbyDrainEuPerTick standby EU/t drain while chunk loading is active ({@code >= 0})
 * @param maxStack                         maximum effective stack count ({@code >= 1})
 * @param metadata                         immutable custom extension metadata map
 */
public record LogisticsUpgradeSpec(
        String upgradeId,
        String itemId,
        Set<UpgradeRole> roles,
        int transformerTiers,
        double energyStorageBonusEu,
        int transferRateBonusPerTick,
        double speedBonus,
        boolean ejector,
        boolean advancedEjector,
        boolean pulling,
        boolean advancedPulling,
        boolean redstoneInverter,
        int chunkLoaderRadius,
        double chunkLoaderStandbyDrainEuPerTick,
        int maxStack,
        Map<String, String> metadata
) {

    /**
     * Functional capability roles fulfilled by a logistics station upgrade.
     */
    public enum UpgradeRole {
        TRANSFORMER,
        ENERGY_STORAGE,
        OVERCLOCKER,
        EJECTOR,
        ADVANCED_EJECTOR,
        PULLING,
        ADVANCED_PULLING,
        REDSTONE_INVERTER,
        CHUNK_LOADER,
        CUSTOM
    }

    /**
     * Compact constructor validating bounds and normalizing roles and capability flags consistently.
     */
    public LogisticsUpgradeSpec {
        upgradeId = normalizeRequired(upgradeId, "upgradeId");
        itemId = normalizeRequired(itemId, "itemId");
        if (transformerTiers < 0) {
            throw new IllegalArgumentException("transformerTiers must be >= 0, got " + transformerTiers);
        }
        if (!Double.isFinite(energyStorageBonusEu) || energyStorageBonusEu < 0.0) {
            throw new IllegalArgumentException(
                    "energyStorageBonusEu must be finite and >= 0, got " + energyStorageBonusEu);
        }
        if (transferRateBonusPerTick < 0) {
            throw new IllegalArgumentException(
                    "transferRateBonusPerTick must be >= 0, got " + transferRateBonusPerTick);
        }
        if (!Double.isFinite(speedBonus) || speedBonus < 0.0) {
            throw new IllegalArgumentException("speedBonus must be finite and >= 0, got " + speedBonus);
        }
        if (chunkLoaderRadius < 0) {
            throw new IllegalArgumentException("chunkLoaderRadius must be >= 0, got " + chunkLoaderRadius);
        }
        if (!Double.isFinite(chunkLoaderStandbyDrainEuPerTick) || chunkLoaderStandbyDrainEuPerTick < 0.0) {
            throw new IllegalArgumentException(
                    "chunkLoaderStandbyDrainEuPerTick must be finite and >= 0, got "
                            + chunkLoaderStandbyDrainEuPerTick);
        }
        maxStack = Math.max(1, maxStack);

        EnumSet<UpgradeRole> synced = EnumSet.noneOf(UpgradeRole.class);
        if (roles != null) {
            synced.addAll(roles);
        }
        if (transformerTiers > 0) {
            synced.add(UpgradeRole.TRANSFORMER);
        }
        if (energyStorageBonusEu > 0.0) {
            synced.add(UpgradeRole.ENERGY_STORAGE);
        }
        if (transferRateBonusPerTick > 0 || speedBonus > 0.0) {
            synced.add(UpgradeRole.OVERCLOCKER);
        }
        if (advancedEjector || synced.contains(UpgradeRole.ADVANCED_EJECTOR)) {
            advancedEjector = true;
            ejector = true;
            synced.add(UpgradeRole.ADVANCED_EJECTOR);
            synced.add(UpgradeRole.EJECTOR);
        } else if (ejector || synced.contains(UpgradeRole.EJECTOR)) {
            ejector = true;
            synced.add(UpgradeRole.EJECTOR);
        }
        if (advancedPulling || synced.contains(UpgradeRole.ADVANCED_PULLING)) {
            advancedPulling = true;
            pulling = true;
            synced.add(UpgradeRole.ADVANCED_PULLING);
            synced.add(UpgradeRole.PULLING);
        } else if (pulling || synced.contains(UpgradeRole.PULLING)) {
            pulling = true;
            synced.add(UpgradeRole.PULLING);
        }
        if (redstoneInverter || synced.contains(UpgradeRole.REDSTONE_INVERTER)) {
            redstoneInverter = true;
            synced.add(UpgradeRole.REDSTONE_INVERTER);
        }
        if (chunkLoaderRadius > 0) {
            synced.add(UpgradeRole.CHUNK_LOADER);
        } else if (synced.contains(UpgradeRole.CHUNK_LOADER)) {
            chunkLoaderRadius = 1;
        }
        if (synced.isEmpty()) {
            synced.add(UpgradeRole.CUSTOM);
        }

        roles = Collections.unmodifiableSet(synced);
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Returns {@code true} if {@link #itemId()} represents an item tag ({@code #namespace:path}). */
    public boolean isTag() {
        return itemId.startsWith("#");
    }

    /** Returns {@code true} if this upgrade carries {@code role}. */
    public boolean hasRole(UpgradeRole role) {
        return role != null && roles.contains(role);
    }

    /** Returns {@code true} if this upgrade enables chunk loading. */
    public boolean isChunkLoader() {
        return chunkLoaderRadius > 0 || roles.contains(UpgradeRole.CHUNK_LOADER);
    }

    /** Creates a fluent builder for {@link LogisticsUpgradeSpec}. */
    public static Builder builder(String upgradeId, String itemId) {
        return new Builder(upgradeId, itemId);
    }

    /** Creates a builder pre-populated with all fields of this spec. */
    public Builder toBuilder() {
        return new Builder(upgradeId, itemId)
                .roles(roles)
                .transformerTiers(transformerTiers)
                .energyStorageBonusEu(energyStorageBonusEu)
                .transferRateBonusPerTick(transferRateBonusPerTick)
                .speedBonus(speedBonus)
                .ejector(ejector)
                .advancedEjector(advancedEjector)
                .pulling(pulling)
                .advancedPulling(advancedPulling)
                .redstoneInverter(redstoneInverter)
                .chunkLoader(chunkLoaderRadius, chunkLoaderStandbyDrainEuPerTick)
                .maxStack(maxStack)
                .metadata(metadata);
    }

    private static String normalizeRequired(String raw, String name) {
        Objects.requireNonNull(raw, name + " must not be null");
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    /** Fluent builder for {@link LogisticsUpgradeSpec}. */
    public static final class Builder {
        private final String upgradeId;
        private final String itemId;
        private final EnumSet<UpgradeRole> roles = EnumSet.noneOf(UpgradeRole.class);
        private int transformerTiers = 0;
        private double energyStorageBonusEu = 0.0;
        private int transferRateBonusPerTick = 0;
        private double speedBonus = 0.0;
        private boolean ejector = false;
        private boolean advancedEjector = false;
        private boolean pulling = false;
        private boolean advancedPulling = false;
        private boolean redstoneInverter = false;
        private int chunkLoaderRadius = 0;
        private double chunkLoaderStandbyDrainEuPerTick = 0.0;
        private int maxStack = 64;
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder(String upgradeId, String itemId) {
            this.upgradeId = normalizeRequired(upgradeId, "upgradeId");
            this.itemId = normalizeRequired(itemId, "itemId");
        }

        public Builder addRole(UpgradeRole role) {
            Objects.requireNonNull(role, "role");
            this.roles.add(role);
            return this;
        }

        public Builder roles(Collection<UpgradeRole> roles) {
            this.roles.clear();
            if (roles != null) {
                this.roles.addAll(roles);
            }
            return this;
        }

        public Builder transformerTiers(int transformerTiers) {
            this.transformerTiers = transformerTiers;
            return this;
        }

        public Builder energyStorageBonusEu(double energyStorageBonusEu) {
            this.energyStorageBonusEu = energyStorageBonusEu;
            return this;
        }

        public Builder transferRateBonusPerTick(int transferRateBonusPerTick) {
            this.transferRateBonusPerTick = transferRateBonusPerTick;
            return this;
        }

        public Builder speedBonus(double speedBonus) {
            this.speedBonus = speedBonus;
            return this;
        }

        public Builder overclocker(int transferRateBonusPerTick, double speedBonus) {
            this.transferRateBonusPerTick = transferRateBonusPerTick;
            this.speedBonus = speedBonus;
            return this;
        }

        public Builder ejector(boolean ejector) {
            this.ejector = ejector;
            return this;
        }

        public Builder advancedEjector(boolean advancedEjector) {
            this.advancedEjector = advancedEjector;
            if (advancedEjector) {
                this.ejector = true;
            }
            return this;
        }

        public Builder pulling(boolean pulling) {
            this.pulling = pulling;
            return this;
        }

        public Builder advancedPulling(boolean advancedPulling) {
            this.advancedPulling = advancedPulling;
            if (advancedPulling) {
                this.pulling = true;
            }
            return this;
        }

        public Builder redstoneInverter(boolean redstoneInverter) {
            this.redstoneInverter = redstoneInverter;
            return this;
        }

        public Builder chunkLoader(int radius, double standbyDrainEuPerTick) {
            this.chunkLoaderRadius = radius;
            this.chunkLoaderStandbyDrainEuPerTick = standbyDrainEuPerTick;
            return this;
        }

        public Builder maxStack(int maxStack) {
            this.maxStack = maxStack;
            return this;
        }

        public Builder metadata(String key, String value) {
            Objects.requireNonNull(key, "key");
            if (value == null) {
                this.metadata.remove(key);
            } else {
                this.metadata.put(key, value);
            }
            return this;
        }

        public Builder metadata(Map<String, String> entries) {
            if (entries != null) {
                this.metadata.putAll(entries);
            }
            return this;
        }

        public LogisticsUpgradeSpec build() {
            return new LogisticsUpgradeSpec(
                    upgradeId,
                    itemId,
                    roles,
                    transformerTiers,
                    energyStorageBonusEu,
                    transferRateBonusPerTick,
                    speedBonus,
                    ejector,
                    advancedEjector,
                    pulling,
                    advancedPulling,
                    redstoneInverter,
                    chunkLoaderRadius,
                    chunkLoaderStandbyDrainEuPerTick,
                    maxStack,
                    metadata
            );
        }
    }
}
