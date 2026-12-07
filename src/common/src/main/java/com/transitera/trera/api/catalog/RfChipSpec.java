package com.transitera.trera.api.catalog;

import com.transitera.trera.core.BlockPos3i;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable open specification for a Radio-Frequency or Quantum communication chip installed in a
 * Cargo Station's RF chip slot.
 *
 * <p>Setting {@code maxRange = Integer.MAX_VALUE} indicates unlimited same-dimension range.
 * Setting {@code crossDimension = true} permits cross-dimension dispatch where supported by the caller.
 *
 * @param chipId               canonical lowercase chip ID (e.g. {@code "trera:rf_chip_1"})
 * @param itemId               qualified item registry ID
 * @param tierIndex            tier rank ({@code >= 1})
 * @param maxRange             maximum Manhattan range in blocks ({@code > 0}; {@link Integer#MAX_VALUE} = unlimited)
 * @param energyCostMultiplier multiplier applied to dispatch energy cost ({@code >= 0}, finite; {@code 1.0} = standard)
 * @param crossDimension       {@code true} if this chip supports cross-dimension links
 * @param metadata             immutable custom extension metadata map
 */
public record RfChipSpec(
        String chipId,
        String itemId,
        int tierIndex,
        int maxRange,
        double energyCostMultiplier,
        boolean crossDimension,
        Map<String, String> metadata
) {

    /** Sentinel value indicating unlimited range within the same dimension. */
    public static final int UNLIMITED_RANGE = Integer.MAX_VALUE;

    /**
     * Compact constructor validating invariants and normalizing IDs.
     */
    public RfChipSpec {
        chipId = normalizeRequired(chipId, "chipId");
        itemId = normalizeRequired(itemId, "itemId");
        if (tierIndex < 1) {
            throw new IllegalArgumentException("tierIndex must be >= 1, got " + tierIndex);
        }
        if (maxRange <= 0) {
            throw new IllegalArgumentException("maxRange must be > 0, got " + maxRange);
        }
        if (!Double.isFinite(energyCostMultiplier) || energyCostMultiplier < 0.0) {
            throw new IllegalArgumentException(
                    "energyCostMultiplier must be finite and >= 0, got " + energyCostMultiplier);
        }
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Convenience constructor with empty metadata. */
    public RfChipSpec(
            String chipId,
            String itemId,
            int tierIndex,
            int maxRange,
            double energyCostMultiplier,
            boolean crossDimension
    ) {
        this(chipId, itemId, tierIndex, maxRange, energyCostMultiplier, crossDimension, Map.of());
    }

    /**
     * Returns {@code true} if this chip grants unlimited range ({@code maxRange == Integer.MAX_VALUE}).
     *
     * @return {@code true} when range is unlimited
     */
    public boolean isUnlimitedRange() {
        return maxRange == UNLIMITED_RANGE;
    }

    /**
     * Returns {@code true} if this chip covers {@code manhattanDistance}.
     *
     * @param manhattanDistance non-negative 3D Manhattan distance
     * @return {@code true} if reachable
     */
    public boolean canReach(int manhattanDistance) {
        return manhattanDistance >= 0 && (isUnlimitedRange() || manhattanDistance <= maxRange);
    }

    /**
     * Returns {@code true} if this chip can link {@code origin} in {@code originDim} to {@code target}
     * in {@code targetDim}.
     *
     * @param originDim origin dimension ID
     * @param origin    origin position
     * @param targetDim target dimension ID
     * @param target    target position
     * @return {@code true} if reachable
     */
    public boolean canReach(String originDim, BlockPos3i origin, String targetDim, BlockPos3i target) {
        Objects.requireNonNull(originDim, "originDim");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(targetDim, "targetDim");
        Objects.requireNonNull(target, "target");
        if (!originDim.equals(targetDim)) {
            return crossDimension;
        }
        return canReach(origin.manhattanDistance(target));
    }

    /** Creates a fluent builder for {@link RfChipSpec}. */
    public static Builder builder(String chipId, String itemId) {
        return new Builder(chipId, itemId);
    }

    /** Creates a builder pre-populated with all fields of this spec. */
    public Builder toBuilder() {
        return new Builder(chipId, itemId)
                .tierIndex(tierIndex)
                .maxRange(maxRange)
                .energyCostMultiplier(energyCostMultiplier)
                .crossDimension(crossDimension)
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

    /** Fluent builder for {@link RfChipSpec}. */
    public static final class Builder {
        private final String chipId;
        private final String itemId;
        private int tierIndex = 1;
        private int maxRange = 256;
        private double energyCostMultiplier = 1.0;
        private boolean crossDimension = false;
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder(String chipId, String itemId) {
            this.chipId = normalizeRequired(chipId, "chipId");
            this.itemId = normalizeRequired(itemId, "itemId");
        }

        public Builder tierIndex(int tierIndex) {
            this.tierIndex = tierIndex;
            return this;
        }

        public Builder maxRange(int maxRange) {
            this.maxRange = maxRange;
            return this;
        }

        public Builder unlimitedRange() {
            this.maxRange = UNLIMITED_RANGE;
            return this;
        }

        public Builder energyCostMultiplier(double energyCostMultiplier) {
            this.energyCostMultiplier = energyCostMultiplier;
            return this;
        }

        public Builder crossDimension(boolean crossDimension) {
            this.crossDimension = crossDimension;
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

        public RfChipSpec build() {
            return new RfChipSpec(
                    chipId,
                    itemId,
                    tierIndex,
                    maxRange,
                    energyCostMultiplier,
                    crossDimension,
                    metadata
            );
        }
    }
}
