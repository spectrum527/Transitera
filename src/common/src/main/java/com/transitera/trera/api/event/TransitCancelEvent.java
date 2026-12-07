package com.transitera.trera.api.event;

import com.transitera.trera.core.TransitRecord;

import java.util.Objects;

/**
 * Immutable event fired when an active transit is cancelled prematurely prior to normal completion.
 *
 * @param dimensionId dimension identifier
 * @param transit     cancelled transit record
 * @param reason      structured cancellation cause
 * @param detail      optional diagnostic detail (empty string if none)
 */
public record TransitCancelEvent(
        String dimensionId,
        TransitRecord transit,
        CancelReason reason,
        String detail
) implements LogisticsEvent {

    /**
     * Structured cause explaining why an active transit was cancelled.
     */
    public enum CancelReason {
        /** The physical vehicle entity was destroyed in the world. */
        DESTROYED,
        /** The origin or target station was broken or unregistered. */
        STATION_BROKEN,
        /** Cancelled by an operator command (e.g. {@code /trera}). */
        COMMAND,
        /** Cancelled programmatically via Java API / addon code. */
        API
    }

    public TransitCancelEvent {
        dimensionId = dimensionId == null ? "" : dimensionId.trim();
        Objects.requireNonNull(transit, "transit");
        Objects.requireNonNull(reason, "reason");
        detail = detail == null ? "" : detail.trim();
    }
}
