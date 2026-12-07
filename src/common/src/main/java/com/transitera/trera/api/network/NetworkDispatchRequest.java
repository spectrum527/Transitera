package com.transitera.trera.api.network;

import com.transitera.trera.core.BlockPos3i;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Programmatic dispatch request submitted via {@link LogisticsNetworkApi#dispatch(NetworkDispatchRequest)}
 * by Computera peripherals, Monetera's {@code LogisticsProvider}, operator commands, or addon mods.
 *
 * @param dimensionId     dimension resource key
 * @param originPos       origin station block position
 * @param targetPos       optional explicit destination station position (null uses station's configured target)
 * @param vehicleId       optional preferred vehicle ID (null auto-selects an available docked vehicle)
 * @param autoReturn      optional auto-return override (null uses station's configured setting)
 * @param ignoreRedstone  {@code true} to bypass redstone trigger requirement (typical for API/command dispatch)
 * @param remoteTriggered {@code true} to mark the dispatch as remotely triggered in events
 * @param requesterId     diagnostic caller identifier (e.g. {@code "mnera:village_trade"}, {@code "cpera"}, {@code "command"})
 * @param metadata        immutable extension metadata map
 */
public record NetworkDispatchRequest(
        String dimensionId,
        BlockPos3i originPos,
        BlockPos3i targetPos,
        String vehicleId,
        Boolean autoReturn,
        boolean ignoreRedstone,
        boolean remoteTriggered,
        String requesterId,
        Map<String, String> metadata
) {

    public NetworkDispatchRequest {
        Objects.requireNonNull(dimensionId, "dimensionId");
        dimensionId = dimensionId.trim();
        if (dimensionId.isEmpty()) {
            throw new IllegalArgumentException("dimensionId must not be blank");
        }
        Objects.requireNonNull(originPos, "originPos");
        vehicleId = vehicleId == null || vehicleId.isBlank()
                ? null
                : vehicleId.trim().toLowerCase(Locale.ROOT);
        requesterId = requesterId == null ? "" : requesterId.trim();
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Creates a fluent builder for a dispatch from {@code (dimensionId, originPos)}. */
    public static Builder builder(String dimensionId, BlockPos3i originPos) {
        return new Builder(dimensionId, originPos);
    }

    /** Fluent builder for {@link NetworkDispatchRequest}. */
    public static final class Builder {
        private final String dimensionId;
        private final BlockPos3i originPos;
        private BlockPos3i targetPos;
        private String vehicleId;
        private Boolean autoReturn;
        private boolean ignoreRedstone = true;
        private boolean remoteTriggered = true;
        private String requesterId = "api";
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder(String dimensionId, BlockPos3i originPos) {
            this.dimensionId = Objects.requireNonNull(dimensionId, "dimensionId");
            this.originPos = Objects.requireNonNull(originPos, "originPos");
        }

        public Builder targetPos(BlockPos3i targetPos) {
            this.targetPos = targetPos;
            return this;
        }

        public Builder vehicleId(String vehicleId) {
            this.vehicleId = vehicleId;
            return this;
        }

        public Builder autoReturn(Boolean autoReturn) {
            this.autoReturn = autoReturn;
            return this;
        }

        public Builder ignoreRedstone(boolean ignoreRedstone) {
            this.ignoreRedstone = ignoreRedstone;
            return this;
        }

        public Builder remoteTriggered(boolean remoteTriggered) {
            this.remoteTriggered = remoteTriggered;
            return this;
        }

        public Builder requesterId(String requesterId) {
            this.requesterId = requesterId;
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

        public NetworkDispatchRequest build() {
            return new NetworkDispatchRequest(
                    dimensionId,
                    originPos,
                    targetPos,
                    vehicleId,
                    autoReturn,
                    ignoreRedstone,
                    remoteTriggered,
                    requesterId,
                    metadata
            );
        }
    }
}
