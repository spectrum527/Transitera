package com.transitera.trera.api.network;

import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyCost;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable freight cost and travel-time quotation returned by {@link LogisticsNetworkApi#quoteFreight}.
 *
 * @param deliverable          {@code true} if the proposed route and vehicle are quotable/deliverable
 * @param vehicleId            canonical lowercase vehicle ID quoted (empty if undeliverable)
 * @param manhattanDistance    3D Manhattan distance between stations ({@code >= 0})
 * @param energyCost           quoted energy cost (non-null when {@code deliverable == true})
 * @param estimatedOneWayTicks estimated one-way transit duration in ticks ({@code >= 0})
 * @param failure              standard {@link DispatchFailure} reason when undeliverable (nullable)
 * @param failureDetail        optional diagnostic message (empty when deliverable)
 */
public record FreightQuoteResult(
        boolean deliverable,
        String vehicleId,
        int manhattanDistance,
        EnergyCost energyCost,
        int estimatedOneWayTicks,
        DispatchFailure failure,
        String failureDetail
) {

    public FreightQuoteResult {
        vehicleId = vehicleId == null ? "" : vehicleId.trim().toLowerCase(Locale.ROOT);
        manhattanDistance = Math.max(0, manhattanDistance);
        estimatedOneWayTicks = Math.max(0, estimatedOneWayTicks);
        failureDetail = failureDetail == null ? "" : failureDetail.trim();
        if (deliverable) {
            Objects.requireNonNull(energyCost, "energyCost must not be null when deliverable");
        }
    }

    /** Creates a deliverable freight quote. */
    public static FreightQuoteResult deliverable(
            String vehicleId,
            int manhattanDistance,
            EnergyCost energyCost,
            int estimatedOneWayTicks
    ) {
        return new FreightQuoteResult(
                true,
                vehicleId,
                manhattanDistance,
                energyCost,
                estimatedOneWayTicks,
                null,
                ""
        );
    }

    /** Creates an undeliverable freight quote. */
    public static FreightQuoteResult undeliverable(DispatchFailure failure, String detail) {
        return new FreightQuoteResult(
                false,
                "",
                0,
                null,
                0,
                failure,
                detail == null ? (failure != null ? failure.translationKey() : "") : detail
        );
    }
}
