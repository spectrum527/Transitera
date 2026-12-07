package com.transitera.trera.api.event;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.PaymentPlan;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.VehicleKind;

import java.util.Locale;
import java.util.Objects;

/**
 * Two-phase lifecycle events fired around vehicle dispatches in
 * {@link com.transitera.trera.core.VirtualTransitEngine}.
 */
public final class DispatchEvent {

    private DispatchEvent() {
    }

    /**
     * Cancellable pre-dispatch event allowing addons to veto launches (with a custom failure key
     * or reason), override required {@link EnergyCost}, or override vehicle cruise speed before
     * payment deduction, bay reservation, and transit registration occur.
     */
    public static final class Pre implements CancellableLogisticsEvent {

        private final String dimensionId;
        private final BlockPos3i originPos;
        private final BlockPos3i targetPos;
        private final String vehicleId;
        private final VehicleKind vehicleKind;
        private final boolean autoReturn;
        private final boolean remoteTriggered;
        private EnergyCost cost;
        private double speed;
        private boolean cancelled;
        private String cancellationReason = "";
        private DispatchFailure failureOverride;

        public Pre(
                String dimensionId,
                BlockPos3i originPos,
                BlockPos3i targetPos,
                String vehicleId,
                VehicleKind vehicleKind,
                boolean autoReturn,
                boolean remoteTriggered,
                EnergyCost cost,
                double speed
        ) {
            this.dimensionId = dimensionId == null ? "" : dimensionId.trim();
            this.originPos = Objects.requireNonNull(originPos, "originPos");
            this.targetPos = Objects.requireNonNull(targetPos, "targetPos");
            Objects.requireNonNull(vehicleId, "vehicleId");
            String normVehicle = vehicleId.trim().toLowerCase(Locale.ROOT);
            if (normVehicle.isEmpty()) {
                throw new IllegalArgumentException("vehicleId must not be blank");
            }
            this.vehicleId = normVehicle;
            this.vehicleKind = vehicleKind;
            this.autoReturn = autoReturn;
            this.remoteTriggered = remoteTriggered;
            this.cost = Objects.requireNonNull(cost, "cost");
            setSpeed(speed);
        }

        public String dimensionId() {
            return dimensionId;
        }

        public BlockPos3i originPos() {
            return originPos;
        }

        public BlockPos3i targetPos() {
            return targetPos;
        }

        public String vehicleId() {
            return vehicleId;
        }

        /** Nullable for open custom vehicles outside the built-in enum. */
        public VehicleKind vehicleKind() {
            return vehicleKind;
        }

        public boolean autoReturn() {
            return autoReturn;
        }

        public boolean remoteTriggered() {
            return remoteTriggered;
        }

        public EnergyCost cost() {
            return cost;
        }

        public void setCost(EnergyCost cost) {
            this.cost = Objects.requireNonNull(cost, "cost");
        }

        public double speed() {
            return speed;
        }

        public void setSpeed(double speed) {
            if (!Double.isFinite(speed) || speed <= 0.0) {
                throw new IllegalArgumentException("speed must be finite and > 0, got " + speed);
            }
            this.speed = speed;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public void setCancelled(boolean cancelled) {
            this.cancelled = cancelled;
        }

        @Override
        public String cancellationReason() {
            return cancellationReason;
        }

        @Override
        public void cancel(String reason) {
            this.cancelled = true;
            this.cancellationReason = reason == null ? "" : reason.trim();
        }

        /**
         * Cancels the dispatch with both a standard {@link DispatchFailure} code and an optional
         * custom translation key / reason message.
         */
        public void cancel(DispatchFailure failure, String reason) {
            this.cancelled = true;
            this.failureOverride = failure;
            this.cancellationReason = reason == null ? "" : reason.trim();
        }

        /** Optional explicit {@link DispatchFailure} override set by a vetoing listener (nullable). */
        public DispatchFailure failureOverride() {
            return failureOverride;
        }
    }

    /**
     * Immutable post-dispatch audit event fired after a vehicle transit has been validated,
     * paid, and registered into {@link com.transitera.trera.core.VirtualTransitEngine}.
     *
     * @param dimensionId     dimension identifier
     * @param transit         newly registered transit record
     * @param payment         resolved payment plan
     * @param remoteTriggered {@code true} if triggered remotely (Operation Terminal / network API)
     */
    public record Post(
            String dimensionId,
            TransitRecord transit,
            PaymentPlan payment,
            boolean remoteTriggered
    ) implements LogisticsEvent {

        public Post {
            dimensionId = dimensionId == null ? "" : dimensionId.trim();
            Objects.requireNonNull(transit, "transit");
            Objects.requireNonNull(payment, "payment");
        }
    }
}
