package com.transitera.trera.api.network;

import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.PaymentPlan;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable outcome of a programmatic {@link LogisticsNetworkApi#dispatch(NetworkDispatchRequest)} call.
 *
 * @param success    {@code true} if the vehicle was dispatched and registered
 * @param transitId  created transit UUID (non-null when {@code success == true})
 * @param transit    initial {@link TransitStatusView} snapshot (non-null when {@code success == true})
 * @param payment    settled {@link PaymentPlan} (nullable if backend waived payment or failed)
 * @param failure    standard {@link DispatchFailure} when failed (nullable on success)
 * @param failureKey localization key or custom event cancellation reason (empty on success)
 * @param message    optional diagnostic message
 */
public record NetworkDispatchOutcome(
        boolean success,
        UUID transitId,
        TransitStatusView transit,
        PaymentPlan payment,
        DispatchFailure failure,
        String failureKey,
        String message
) {

    public NetworkDispatchOutcome {
        failureKey = failureKey == null ? "" : failureKey.trim();
        message = message == null ? "" : message.trim();
        if (success) {
            Objects.requireNonNull(transitId, "transitId must not be null on success");
            Objects.requireNonNull(transit, "transit must not be null on success");
        }
    }

    /** Creates a successful dispatch outcome. */
    public static NetworkDispatchOutcome ok(TransitStatusView transit, PaymentPlan payment) {
        Objects.requireNonNull(transit, "transit");
        return new NetworkDispatchOutcome(
                true,
                transit.transitId(),
                transit,
                payment,
                null,
                "",
                ""
        );
    }

    /** Creates a failed dispatch outcome from a standard {@link DispatchFailure}. */
    public static NetworkDispatchOutcome fail(DispatchFailure failure) {
        Objects.requireNonNull(failure, "failure");
        return new NetworkDispatchOutcome(
                false,
                null,
                null,
                null,
                failure,
                failure.translationKey(),
                ""
        );
    }

    /** Creates a failed dispatch outcome with an explicit failure key and diagnostic message. */
    public static NetworkDispatchOutcome fail(
            DispatchFailure failure,
            String failureKey,
            String message
    ) {
        String key = (failureKey == null || failureKey.isBlank())
                ? (failure != null ? failure.translationKey() : "")
                : failureKey;
        return new NetworkDispatchOutcome(false, null, null, null, failure, key, message);
    }
}
