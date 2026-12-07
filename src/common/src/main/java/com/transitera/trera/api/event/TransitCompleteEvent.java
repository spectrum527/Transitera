package com.transitera.trera.api.event;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.TransitRecord;

import java.util.Objects;

/**
 * Immutable event fired when a transit reaches {@link com.transitera.trera.core.TransitPhase#COMPLETED}
 * and is removed from active simulation.
 *
 * @param dimensionId     dimension identifier
 * @param transit         completed transit record
 * @param finalStationPos authoritative station position where the vehicle docked
 * @param returnAborted   {@code true} if auto-return was aborted at target (e.g. broken station or veto)
 */
public record TransitCompleteEvent(
        String dimensionId,
        TransitRecord transit,
        BlockPos3i finalStationPos,
        boolean returnAborted
) implements LogisticsEvent {

    public TransitCompleteEvent {
        dimensionId = dimensionId == null ? "" : dimensionId.trim();
        Objects.requireNonNull(transit, "transit");
        Objects.requireNonNull(finalStationPos, "finalStationPos");
    }
}
