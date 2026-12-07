package com.transitera.trera.api.remote;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable outcome returned by {@link RemoteStationTarget#performAction(RemoteStationAction)}.
 *
 * @param success               {@code true} if the remote action succeeded
 * @param statusKey             localization key or machine-readable status code
 * @param message               optional human-readable diagnostic message (empty if none)
 * @param consumeTerminalEnergy {@code true} if the Operation Terminal should deduct remote dispatch energy
 * @param metadata              immutable extension result metadata
 */
public record RemoteStationActionResult(
        boolean success,
        String statusKey,
        String message,
        boolean consumeTerminalEnergy,
        Map<String, String> metadata
) {

    public RemoteStationActionResult {
        statusKey = statusKey == null ? "" : statusKey.trim();
        message = message == null ? "" : message.trim();
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Creates a successful action result. */
    public static RemoteStationActionResult ok(String statusKey, boolean consumeTerminalEnergy) {
        return new RemoteStationActionResult(true, statusKey, "", consumeTerminalEnergy, Map.of());
    }

    /** Creates a successful action result with a diagnostic message. */
    public static RemoteStationActionResult ok(
            String statusKey,
            String message,
            boolean consumeTerminalEnergy
    ) {
        return new RemoteStationActionResult(true, statusKey, message, consumeTerminalEnergy, Map.of());
    }

    /** Creates a failed action result (never bills terminal energy). */
    public static RemoteStationActionResult fail(String statusKey) {
        return new RemoteStationActionResult(false, statusKey, "", false, Map.of());
    }

    /** Creates a failed action result with a diagnostic message. */
    public static RemoteStationActionResult fail(String statusKey, String message) {
        return new RemoteStationActionResult(false, statusKey, message, false, Map.of());
    }
}
