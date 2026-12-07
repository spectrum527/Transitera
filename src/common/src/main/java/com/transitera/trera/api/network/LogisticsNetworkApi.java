package com.transitera.trera.api.network;

import com.transitera.trera.api.event.TransitCancelEvent;
import com.transitera.trera.core.BlockPos3i;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Open, thread-safe network facade exposing dimension-wide and cross-dimension queries for
 * registered stations (including unloaded chunks), active transits and ETA ticks, freight quoting,
 * target updates, programmatic dispatch, and transit cancellation.
 *
 * <p>Designed as the primary integration surface for Computera ({@code cpera}) peripherals,
 * Monetera ({@code mnera})'s {@code LogisticsProvider}, operator {@code /trera} commands, and
 * third-party logistics addons.
 */
public interface LogisticsNetworkApi {

    /** Registers or replaces the backend handling {@code backend.dimensionId()}. */
    void registerBackend(LogisticsNetworkBackend backend);

    /** Unregisters the backend for {@code dimensionId} (e.g. on server/level unload). */
    boolean unregisterBackend(String dimensionId);

    /** Removes all registered dimension backends. */
    void clearBackends();

    /** Returns an unmodifiable set of all currently registered dimension IDs. */
    Set<String> registeredDimensions();

    /** Looks up the backend registered for {@code dimensionId}. */
    Optional<LogisticsNetworkBackend> backend(String dimensionId);

    /** Lists all stations across all registered dimensions (including unloaded chunks). */
    List<StationStatusView> listAllStations();

    /** Lists all stations registered in {@code dimensionId} (including unloaded chunks). */
    List<StationStatusView> listStations(String dimensionId);

    /** Finds all stations in {@code dimensionId} within horizontal {@code radiusBlocks} of {@code center}. */
    List<StationStatusView> findStationsWithinRadius(String dimensionId, BlockPos3i center, int radiusBlocks);

    /** Looks up a single station at {@code (dimensionId, pos)}. */
    Optional<StationStatusView> getStation(String dimensionId, BlockPos3i pos);

    /** Lists all active transits across all registered dimensions with ETA telemetry. */
    List<TransitStatusView> listAllActiveTransits();

    /** Lists all active transits in {@code dimensionId} with ETA telemetry. */
    List<TransitStatusView> listActiveTransits(String dimensionId);

    /** Finds an active transit by UUID across all registered dimensions. */
    Optional<TransitStatusView> getTransit(UUID transitId);

    /** Finds an active transit by UUID inside {@code dimensionId}. */
    Optional<TransitStatusView> getTransit(String dimensionId, UUID transitId);

    /** Quotes freight cost and estimated one-way travel time between two stations in {@code dimensionId}. */
    FreightQuoteResult quoteFreight(
            String dimensionId,
            BlockPos3i originPos,
            BlockPos3i targetPos,
            String vehicleId,
            boolean autoReturn
    );

    /** Updates the configured destination and/or auto-return flag on a station. */
    boolean updateStationTarget(
            String dimensionId,
            BlockPos3i stationPos,
            BlockPos3i targetPos,
            Boolean autoReturn
    );

    /** Dispatches a vehicle programmatically via the target dimension's backend. */
    NetworkDispatchOutcome dispatch(NetworkDispatchRequest request);

    /** Cancels an active transit inside {@code dimensionId}. */
    boolean cancelTransit(String dimensionId, UUID transitId, TransitCancelEvent.CancelReason reason);

    /** Searches all registered dimensions and cancels the active transit with {@code transitId}. */
    boolean cancelTransit(UUID transitId, TransitCancelEvent.CancelReason reason);
}
