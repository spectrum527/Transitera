package com.transitera.trera.api.remote;

import com.transitera.trera.core.BlockPos3i;

import java.util.Optional;

/**
 * Adapter allowing addons to expose third-party block entities or stations as
 * {@link RemoteStationTarget}s without requiring those classes to directly implement
 * {@link RemoteStationTarget} or subclass Transitera's station block entities.
 */
public interface RemoteStationAdapter {

    /**
     * Unique canonical adapter identifier (e.g. {@code "addon:create_train_station_adapter"}).
     *
     * @return non-blank adapter ID
     */
    String adapterId();

    /**
     * Deterministic evaluation priority (lower runs earlier). Defaults to {@code 100}.
     *
     * @return priority integer
     */
    default int priority() {
        return 100;
    }

    /**
     * Attempts to adapt the world block/block-entity at {@code (dimensionId, pos)} into a
     * {@link RemoteStationTarget}.
     *
     * @param dimensionId dimension resource key
     * @param pos         adjacent block coordinate
     * @param blockId     qualified lowercase block registry ID (may be empty if unknown)
     * @param hostObject  platform block entity or station handle (nullable)
     * @return adapted target, or empty if this adapter does not handle the block
     */
    Optional<RemoteStationTarget> adapt(
            String dimensionId,
            BlockPos3i pos,
            String blockId,
            Object hostObject
    );
}
