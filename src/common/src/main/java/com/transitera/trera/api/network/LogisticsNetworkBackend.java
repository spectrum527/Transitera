package com.transitera.trera.api.network;

import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.api.event.TransitCancelEvent;
import com.transitera.trera.api.routing.FreightCostContext;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.EnergyCostCalculator;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.VirtualTransitEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Per-dimension backend contract registered into {@link LogisticsNetworkApi} by platform
 * {@code LogisticsLevelManager} instances (or headless pure-Java engines in unit tests).
 *
 * <p>Default method implementations provide full unloaded-chunk station discovery, active transit
 * telemetry/ETA queries, freight quoting, and transit cancellation directly from
 * {@link #stationRegistry()} and {@link #transitEngine()}. Platform backends override
 * {@link #listStations()}, {@link #getStation(BlockPos3i)}, {@link #updateStationTarget}, and
 * {@link #dispatch(NetworkDispatchRequest)} to enrich views with live loaded block entity data
 * and trigger real cargo/FE dispatches.
 */
public interface LogisticsNetworkBackend {

    /**
     * Dimension resource key managed by this backend (e.g. {@code "minecraft:overworld"}).
     *
     * @return non-blank dimension ID
     */
    String dimensionId();

    /**
     * Authoritative dimension-scoped {@link StationRegistry} (includes unloaded chunks).
     *
     * @return station registry
     */
    StationRegistry stationRegistry();

    /**
     * Authoritative dimension-scoped {@link VirtualTransitEngine}.
     *
     * @return virtual transit engine
     */
    VirtualTransitEngine transitEngine();

    /**
     * Returns views of every registered station in this dimension, including unloaded chunks.
     */
    default List<StationStatusView> listStations() {
        StationRegistry registry = stationRegistry();
        List<StationEntry> entries = registry.snapshot();
        List<StationStatusView> views = new ArrayList<>(entries.size());
        for (StationEntry entry : entries) {
            views.add(StationStatusView.fromStationEntry(
                    dimensionId(),
                    entry,
                    registry.stationTypeIdOf(entry.pos()).orElse(entry.type().blockId()),
                    registry.customExtensionsOf(entry.pos())
            ));
        }
        return Collections.unmodifiableList(views);
    }

    /**
     * Looks up a single station view at {@code pos}.
     */
    default Optional<StationStatusView> getStation(BlockPos3i pos) {
        StationRegistry registry = stationRegistry();
        return registry.get(pos).map(entry -> StationStatusView.fromStationEntry(
                dimensionId(),
                entry,
                registry.stationTypeIdOf(entry.pos()).orElse(entry.type().blockId()),
                registry.customExtensionsOf(entry.pos())
        ));
    }

    /**
     * Finds all stations within horizontal {@code radiusBlocks} of {@code center}, sorted by distance.
     */
    default List<StationStatusView> findStationsWithinRadius(BlockPos3i center, int radiusBlocks) {
        StationRegistry registry = stationRegistry();
        List<StationEntry> entries = registry.findWithinRadius(center, radiusBlocks);
        List<StationStatusView> views = new ArrayList<>(entries.size());
        for (StationEntry entry : entries) {
            views.add(getStation(entry.pos()).orElseGet(() -> StationStatusView.fromStationEntry(
                    dimensionId(),
                    entry,
                    registry.stationTypeIdOf(entry.pos()).orElse(entry.type().blockId()),
                    registry.customExtensionsOf(entry.pos())
            )));
        }
        return Collections.unmodifiableList(views);
    }

    /**
     * Returns telemetry views (with remaining distance and ETA ticks) for all active transits in this dimension.
     */
    default List<TransitStatusView> listActiveTransits() {
        List<TransitStatusView> views = new ArrayList<>();
        for (TransitRecord record : transitEngine().activeTransits()) {
            views.add(TransitStatusView.fromTransitRecord(dimensionId(), record));
        }
        return Collections.unmodifiableList(views);
    }

    /**
     * Looks up a single active transit view by {@code transitId}.
     */
    default Optional<TransitStatusView> getTransit(UUID transitId) {
        return transitEngine().getTransit(transitId)
                .map(rec -> TransitStatusView.fromTransitRecord(dimensionId(), rec));
    }

    /**
     * Quotes freight energy cost and estimated one-way ticks between two registered stations in
     * this dimension without requiring their chunks to be loaded.
     *
     * @param originPos  origin station position
     * @param targetPos  target station position
     * @param vehicleId  optional explicit vehicle ID (null picks default vehicle for station type)
     * @param autoReturn whether round-trip auto-return is requested
     * @return freight quote result
     */
    default FreightQuoteResult quoteFreight(
            BlockPos3i originPos,
            BlockPos3i targetPos,
            String vehicleId,
            boolean autoReturn
    ) {
        if (originPos == null || targetPos == null) {
            return FreightQuoteResult.undeliverable(DispatchFailure.NO_TARGET, "Missing station coordinates");
        }
        if (originPos.equals(targetPos)) {
            return FreightQuoteResult.undeliverable(DispatchFailure.SAME_STATION, "Origin equals target");
        }
        Optional<StationEntry> originOpt = stationRegistry().get(originPos);
        Optional<StationEntry> targetOpt = stationRegistry().get(targetPos);
        if (originOpt.isEmpty() || targetOpt.isEmpty() || originOpt.get().type() != targetOpt.get().type()) {
            return FreightQuoteResult.undeliverable(
                    DispatchFailure.TARGET_NOT_FOUND, "Stations absent or incompatible");
        }

        StationEntry origin = originOpt.get();
        String resolvedVehicleId = (vehicleId == null || vehicleId.isBlank())
                ? (origin.type() == StationType.SMART_PORT
                        ? VehicleSpecRegistry.ELECTRIC_CARGO_BOAT_ID
                        : VehicleSpecRegistry.STANDARD_DRONE_ID)
                : vehicleId;

        Optional<VehicleSpec> vehicleOpt = TransiteraApi.vehicles().get(resolvedVehicleId);
        if (vehicleOpt.isEmpty()) {
            return FreightQuoteResult.undeliverable(
                    DispatchFailure.INVALID_VEHICLE_FOR_STATION, "Unknown vehicleId: " + resolvedVehicleId);
        }
        VehicleSpec vehicle = vehicleOpt.get();
        boolean expectedAirborne = origin.type() == StationType.CARGO_STATION;
        if (vehicle.airborne() != expectedAirborne) {
            return FreightQuoteResult.undeliverable(
                    DispatchFailure.INVALID_VEHICLE_FOR_STATION,
                    "Vehicle " + vehicle.vehicleId() + " incompatible with " + origin.type());
        }

        int manhattan = originPos.manhattanDistance(targetPos);
        RfChipSpec chipSpec = null;
        if (vehicle.airborne()) {
            Optional<StationStatusView> originView = getStation(originPos);
            if (originView.isPresent() && !originView.get().rfChipId().isEmpty()) {
                chipSpec = TransiteraApi.rfChips().findByItemId(originView.get().rfChipId()).orElse(null);
                String count = originView.get().metadata().get("trera:signal_amplifiers");
                if (count != null && count.matches("[1-4]")) {
                    chipSpec = UpgradeSummary.amplify(chipSpec, Integer.parseInt(count));
                }
            }
        }

        FreightCostContext ctx = FreightCostContext.builder(vehicle)
                .dimensionId(dimensionId())
                .endpoints(originPos, targetPos)
                .rfChip(chipSpec)
                .autoReturn(autoReturn)
                .build();

        EnergyCost cost;
        if (vehicle.airborne()) {
            if (chipSpec != null && !chipSpec.canReach(manhattan)) {
                return FreightQuoteResult.undeliverable(
                        DispatchFailure.OUT_OF_RF_RANGE,
                        "Distance " + manhattan + " exceeds RF chip range " + chipSpec.maxRange());
            }
            cost = EnergyCostCalculator.quoteCost(ctx);
        } else {
            cost = EnergyCostCalculator.boatCost(autoReturn, ctx);
        }

        double speed = Math.max(0.05, vehicle.baseSpeed() * TransiteraApi.config().speedMultiplier());
        double estimatedDist = vehicle.airborne()
                ? originPos.distanceTo(targetPos) + 32.0
                : manhattan;
        int etaTicks = Math.max(1, (int) Math.ceil(estimatedDist / speed));
        return FreightQuoteResult.deliverable(vehicle.vehicleId(), manhattan, cost, etaTicks);
    }

    /**
     * Updates a station's configured target and/or auto-return setting if supported by this backend.
     *
     * @param stationPos station block position
     * @param targetPos  new target station coordinates (nullable to clear)
     * @param autoReturn optional new auto-return toggle (nullable to leave unchanged)
     * @return {@code true} if the station was updated
     */
    default boolean updateStationTarget(BlockPos3i stationPos, BlockPos3i targetPos, Boolean autoReturn) {
        return false;
    }

    /**
     * Executes a programmatic vehicle dispatch via this dimension's backend.
     *
     * @param request dispatch request
     * @return dispatch outcome
     */
    default NetworkDispatchOutcome dispatch(NetworkDispatchRequest request) {
        return NetworkDispatchOutcome.fail(
                DispatchFailure.NO_VEHICLE,
                DispatchFailure.NO_VEHICLE.translationKey(),
                "Dispatch not supported by read-only backend for dimension " + dimensionId()
        );
    }

    /**
     * Cancels an active transit in this dimension and fires
     * {@link com.transitera.trera.api.event.TransitCancelEvent}.
     */
    default boolean cancelTransit(UUID transitId, TransitCancelEvent.CancelReason reason) {
        return transitEngine().cancelTransit(transitId, reason, "");
    }
}
