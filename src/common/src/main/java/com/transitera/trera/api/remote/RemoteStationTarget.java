package com.transitera.trera.api.remote;

/**
 * Open pure-Java contract implemented by Transitera's native stations or third-party addon
 * stations/block entities so they can be discovered by Communication Base Stations and operated
 * remotely via the Operation Terminal without subclassing internal block entity classes.
 */
public interface RemoteStationTarget {

    /**
     * Captures a live {@link RemoteStationSnapshot} describing this station's identity, energy
     * buffer, online state, and status key.
     *
     * @return non-null remote station snapshot
     */
    RemoteStationSnapshot snapshot();

    /**
     * Server-side permission check for a terminal user. Re-evaluated for listing, opening,
     * continued menu access and every command. The actor is the authenticated player's UUID.
     * Implementations may also enforce their own menu-specific checks.
     */
    default boolean allowsTerminalAccess(String actorId) {
        return true;
    }

    /**
     * Returns whether this station recognizes and accepts {@code actionId}.
     *
     * @param actionId canonical lowercase action ID
     * @return {@code true} if supported
     */
    default boolean supportsAction(String actionId) {
        return actionId != null && !actionId.isBlank();
    }

    /**
     * Executes a remote command triggered from an Operation Terminal or programmatic API.
     *
     * @param action remote action request
     * @return non-null action outcome
     */
    RemoteStationActionResult performAction(RemoteStationAction action);
}
