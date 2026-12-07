package com.transitera.trera.api.event;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.TransitRecord;

import java.util.Objects;

/**
 * Immutable event fired after an arrived vehicle attempts to unload cargo into its target station
 * and adjacent containers.
 *
 * @param dimensionId        dimension identifier
 * @param transit            arrived transit record
 * @param targetPos          target station block position
 * @param acceptedItemCount  total items transferred out of the vehicle during this unload attempt ({@code >= 0})
 * @param remainingItemCount items remaining inside the vehicle after this unload attempt ({@code >= 0})
 * @param completed          {@code true} when unloading finished and the vehicle may dock or return
 */
public record CargoUnloadEvent(
        String dimensionId,
        TransitRecord transit,
        BlockPos3i targetPos,
        int acceptedItemCount,
        int remainingItemCount,
        boolean completed
) implements LogisticsEvent {

    public CargoUnloadEvent {
        dimensionId = dimensionId == null ? "" : dimensionId.trim();
        Objects.requireNonNull(transit, "transit");
        Objects.requireNonNull(targetPos, "targetPos");
        if (acceptedItemCount < 0) {
            throw new IllegalArgumentException("acceptedItemCount must be >= 0, got " + acceptedItemCount);
        }
        if (remainingItemCount < 0) {
            throw new IllegalArgumentException("remainingItemCount must be >= 0, got " + remainingItemCount);
        }
    }
}
