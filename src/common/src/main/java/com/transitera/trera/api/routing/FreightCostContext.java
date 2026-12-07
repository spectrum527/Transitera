package com.transitera.trera.api.routing;

import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.core.BlockPos3i;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable input context supplied to {@link FreightCostModifier}s inside {@link FreightCostPipeline}.
 *
 * @param dimensionId       dimension resource key (empty if unspecified)
 * @param originPos         origin station position (nullable when quoting by raw distance)
 * @param targetPos         target station position (nullable when quoting by raw distance)
 * @param manhattanDistance non-negative 3D Manhattan distance between endpoints
 * @param vehicleId         canonical lowercase vehicle ID
 * @param vehicleSpec       resolved vehicle specification (nullable)
 * @param rfChip            installed RF chip specification (nullable for boats or unspecified)
 * @param autoReturn        {@code true} if auto-return is enabled
 * @param returnLeg         {@code true} when computing target-side return leg cost
 * @param remoteTriggered   {@code true} when triggered via remote terminal / API
 * @param metadata          immutable custom extension attributes (e.g. weather, biome, terrain flags)
 */
public record FreightCostContext(
        String dimensionId,
        BlockPos3i originPos,
        BlockPos3i targetPos,
        int manhattanDistance,
        String vehicleId,
        VehicleSpec vehicleSpec,
        RfChipSpec rfChip,
        boolean autoReturn,
        boolean returnLeg,
        boolean remoteTriggered,
        Map<String, String> metadata
) {

    public FreightCostContext {
        dimensionId = dimensionId == null ? "" : dimensionId.trim();
        if (manhattanDistance < 0) {
            throw new IllegalArgumentException("manhattanDistance must be >= 0, got " + manhattanDistance);
        }
        vehicleId = vehicleId == null ? "" : vehicleId.trim().toLowerCase(Locale.ROOT);
        if (vehicleId.isEmpty() && vehicleSpec != null) {
            vehicleId = vehicleSpec.vehicleId();
        }
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Creates a fluent builder initialized with {@code vehicleId}. */
    public static Builder builder(String vehicleId) {
        return new Builder(vehicleId);
    }

    /** Creates a fluent builder initialized from {@code vehicleSpec}. */
    public static Builder builder(VehicleSpec vehicleSpec) {
        Objects.requireNonNull(vehicleSpec, "vehicleSpec");
        return new Builder(vehicleSpec.vehicleId()).vehicleSpec(vehicleSpec);
    }

    /** Fluent builder for {@link FreightCostContext}. */
    public static final class Builder {
        private String dimensionId = "";
        private BlockPos3i originPos;
        private BlockPos3i targetPos;
        private int manhattanDistance = 0;
        private final String vehicleId;
        private VehicleSpec vehicleSpec;
        private RfChipSpec rfChip;
        private boolean autoReturn;
        private boolean returnLeg;
        private boolean remoteTriggered;
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder(String vehicleId) {
            this.vehicleId = vehicleId == null ? "" : vehicleId.trim().toLowerCase(Locale.ROOT);
        }

        public Builder dimensionId(String dimensionId) {
            this.dimensionId = dimensionId == null ? "" : dimensionId.trim();
            return this;
        }

        public Builder originPos(BlockPos3i originPos) {
            this.originPos = originPos;
            return this;
        }

        public Builder targetPos(BlockPos3i targetPos) {
            this.targetPos = targetPos;
            return this;
        }

        public Builder endpoints(BlockPos3i originPos, BlockPos3i targetPos) {
            this.originPos = originPos;
            this.targetPos = targetPos;
            if (originPos != null && targetPos != null) {
                this.manhattanDistance = originPos.manhattanDistance(targetPos);
            }
            return this;
        }

        public Builder manhattanDistance(int manhattanDistance) {
            this.manhattanDistance = manhattanDistance;
            return this;
        }

        public Builder vehicleSpec(VehicleSpec vehicleSpec) {
            this.vehicleSpec = vehicleSpec;
            return this;
        }

        public Builder rfChip(RfChipSpec rfChip) {
            this.rfChip = rfChip;
            return this;
        }

        public Builder autoReturn(boolean autoReturn) {
            this.autoReturn = autoReturn;
            return this;
        }

        public Builder returnLeg(boolean returnLeg) {
            this.returnLeg = returnLeg;
            return this;
        }

        public Builder remoteTriggered(boolean remoteTriggered) {
            this.remoteTriggered = remoteTriggered;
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

        public FreightCostContext build() {
            int distance = manhattanDistance;
            if (distance == 0 && originPos != null && targetPos != null && !originPos.equals(targetPos)) {
                distance = originPos.manhattanDistance(targetPos);
            }
            return new FreightCostContext(
                    dimensionId,
                    originPos,
                    targetPos,
                    distance,
                    vehicleId,
                    vehicleSpec,
                    rfChip,
                    autoReturn,
                    returnLeg,
                    remoteTriggered,
                    metadata
            );
        }
    }
}
