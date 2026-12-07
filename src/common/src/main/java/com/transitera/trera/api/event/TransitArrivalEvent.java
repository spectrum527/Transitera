package com.transitera.trera.api.event;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.TransitRecord;

import java.util.Objects;

/**
 * Immutable event fired when an outbound vehicle reaches its target station and enters
 * {@link com.transitera.trera.core.TransitPhase#ARRIVED_UNLOADING}.
 *
 * @param dimensionId dimension identifier
 * @param transit     arrived transit record
 * @param targetPos   target station block position
 */
public record TransitArrivalEvent(
        String dimensionId,
        TransitRecord transit,
        BlockPos3i targetPos
) implements LogisticsEvent {

    public TransitArrivalEvent {
        dimensionId = dimensionId == null ? "" : dimensionId.trim();
        Objects.requireNonNull(transit, "transit");
        Objects.requireNonNull(targetPos, "targetPos");
    }
}
