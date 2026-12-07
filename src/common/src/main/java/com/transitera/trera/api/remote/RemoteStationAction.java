package com.transitera.trera.api.remote;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable remote command sent to a {@link RemoteStationTarget} via an Operation Terminal,
 * Communication Base Station, or programmatic API caller.
 *
 * @param actionId   canonical lowercase action identifier (e.g. {@link #ACTION_DISPATCH})
 * @param actorId    optional caller identifier (player UUID string, {@code "command"}, {@code "api"}, etc.)
 * @param parameters immutable key-value parameter map
 */
public record RemoteStationAction(
        String actionId,
        String actorId,
        Map<String, String> parameters
) {

    /** Standard action: dispatch a docked vehicle from the station. */
    public static final String ACTION_DISPATCH = "trera:dispatch";

    /** Standard action: update the configured destination coordinates. */
    public static final String ACTION_SET_TARGET = "trera:set_target";

    /** Standard action: toggle auto-return mode. */
    public static final String ACTION_TOGGLE_AUTO_RETURN = "trera:toggle_auto_return";

    /** Standard action: toggle EU-first / battery-first energy priority. */
    public static final String ACTION_TOGGLE_PRIORITY = "trera:toggle_priority";

    /** Standard action: open remote station control screen. */
    public static final String ACTION_OPEN_UI = "trera:open_ui";

    public RemoteStationAction {
        Objects.requireNonNull(actionId, "actionId");
        actionId = actionId.trim().toLowerCase(Locale.ROOT);
        if (actionId.isEmpty()) {
            throw new IllegalArgumentException("actionId must not be blank");
        }
        actorId = actorId == null ? "" : actorId.trim();
        parameters = parameters == null || parameters.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    /** Creates an action with no actor or parameters. */
    public static RemoteStationAction of(String actionId) {
        return new RemoteStationAction(actionId, "", Map.of());
    }

    /** Creates an action with parameters. */
    public static RemoteStationAction of(String actionId, Map<String, String> parameters) {
        return new RemoteStationAction(actionId, "", parameters);
    }

    /** Creates a standard remote dispatch action. */
    public static RemoteStationAction dispatch(String actorId) {
        return new RemoteStationAction(ACTION_DISPATCH, actorId, Map.of());
    }

    /** Reads a parameter value or returns {@code defaultValue} if absent. */
    public String parameter(String key, String defaultValue) {
        if (key == null) {
            return defaultValue;
        }
        return parameters.getOrDefault(key, defaultValue);
    }
}
