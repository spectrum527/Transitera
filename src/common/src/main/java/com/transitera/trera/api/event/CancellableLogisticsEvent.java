package com.transitera.trera.api.event;

/**
 * {@link LogisticsEvent} sub-interface for pre-phase lifecycle events that listeners may veto
 * with an optional localization key or human-readable cancellation reason.
 */
public interface CancellableLogisticsEvent extends LogisticsEvent {

    /**
     * Returns {@code true} if a listener has cancelled this event.
     *
     * @return {@code true} when cancelled
     */
    boolean isCancelled();

    /**
     * Updates the cancellation flag of this event.
     *
     * @param cancelled {@code true} to veto the operation
     */
    void setCancelled(boolean cancelled);

    /**
     * Returns the optional cancellation reason or localization key supplied by the vetoing listener
     * (empty string if none was supplied).
     *
     * @return non-null cancellation reason string
     */
    String cancellationReason();

    /**
     * Cancels this event with a custom localization key or reason message.
     *
     * @param reason cancellation reason or translation key (nullable)
     */
    void cancel(String reason);

    /**
     * Cancels this event without a custom reason message.
     */
    default void cancel() {
        setCancelled(true);
    }
}
