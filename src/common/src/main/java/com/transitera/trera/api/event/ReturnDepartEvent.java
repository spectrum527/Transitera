package com.transitera.trera.api.event;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.TransitRecord;

import java.util.Objects;

/**
 * Two-phase lifecycle events fired when an auto-returning vehicle prepares to depart on its
 * return leg from {@code targetPos} back to {@code originPos}.
 */
public final class ReturnDepartEvent {

    private ReturnDepartEvent() {
    }

    /**
     * Cancellable pre-return event allowing addons to delay/veto a return departure or adjust
     * target-side return {@link EnergyCost} before target energy deduction occurs.
     *
     * <p>For non-prepaid returns (e.g. drones), cancelling this event holds the vehicle in
     * {@link com.transitera.trera.core.TransitPhase#WAITING_RETURN_ENERGY} without charging energy
     * or leaking origin bay reservations. For prepaid boat returns, cancelling aborts the return
     * leg and completes the transit cleanly at the target station.
     */
    public static final class Pre implements CancellableLogisticsEvent {

        private final String dimensionId;
        private final TransitRecord transit;
        private final BlockPos3i targetPos;
        private final BlockPos3i originPos;
        private final boolean prepaid;
        private EnergyCost returnCost;
        private boolean cancelled;
        private String cancellationReason = "";

        public Pre(
                String dimensionId,
                TransitRecord transit,
                BlockPos3i targetPos,
                BlockPos3i originPos,
                boolean prepaid,
                EnergyCost returnCost
        ) {
            this.dimensionId = dimensionId == null ? "" : dimensionId.trim();
            this.transit = Objects.requireNonNull(transit, "transit");
            this.targetPos = Objects.requireNonNull(targetPos, "targetPos");
            this.originPos = Objects.requireNonNull(originPos, "originPos");
            this.prepaid = prepaid;
            this.returnCost = returnCost == null ? new EnergyCost(0.0, 0) : returnCost;
        }

        public String dimensionId() {
            return dimensionId;
        }

        public TransitRecord transit() {
            return transit;
        }

        public BlockPos3i targetPos() {
            return targetPos;
        }

        public BlockPos3i originPos() {
            return originPos;
        }

        public boolean prepaid() {
            return prepaid;
        }

        public EnergyCost returnCost() {
            return returnCost;
        }

        public void setReturnCost(EnergyCost returnCost) {
            this.returnCost = Objects.requireNonNull(returnCost, "returnCost");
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
    }

    /**
     * Immutable post-return-departure event fired once a vehicle transitions into
     * {@link com.transitera.trera.core.TransitPhase#EN_ROUTE_RETURN}.
     *
     * @param dimensionId    dimension identifier
     * @param transit        returning transit record
     * @param targetPos      departure station of return leg
     * @param originPos      home destination station of return leg
     * @param prepaid        {@code true} if return was prepaid at origin
     * @param paidReturnCost return cost settled at target ({@code (0, 0)} when prepaid)
     */
    public record Post(
            String dimensionId,
            TransitRecord transit,
            BlockPos3i targetPos,
            BlockPos3i originPos,
            boolean prepaid,
            EnergyCost paidReturnCost
    ) implements LogisticsEvent {

        public Post {
            dimensionId = dimensionId == null ? "" : dimensionId.trim();
            Objects.requireNonNull(transit, "transit");
            Objects.requireNonNull(targetPos, "targetPos");
            Objects.requireNonNull(originPos, "originPos");
            paidReturnCost = paidReturnCost == null ? new EnergyCost(0.0, 0) : paidReturnCost;
        }
    }
}
