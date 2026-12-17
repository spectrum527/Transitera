package com.transitera.trera.core;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.api.event.CargoUnloadEvent;
import com.transitera.trera.api.event.DispatchEvent;
import com.transitera.trera.api.event.LogisticsEventBus;
import com.transitera.trera.api.event.ReturnDepartEvent;
import com.transitera.trera.api.event.TransitArrivalEvent;
import com.transitera.trera.api.event.TransitCancelEvent;
import com.transitera.trera.api.event.TransitCompleteEvent;
import com.transitera.trera.api.routing.FreightCostContext;
import com.transitera.trera.api.routing.FreightCostPipeline;
import com.transitera.trera.api.routing.RoutePlanner;
import com.transitera.trera.api.routing.RoutePlannerRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Create-train style virtual simulation engine managing all active Electric Smart Cargo Boats
 * and Transport/Heavy Drones across loaded and unloaded chunks within one dimension.
 * <p>
 * Platform layers invoke {@link #tick(TransitWorldBridge)} once per server level tick and act
 * upon the returned {@link TickReport} to materialize, synchronize, dematerialize, or dock
 * physical Minecraft entities without losing cargo or state across chunk boundaries or restarts.
 */
public final class VirtualTransitEngine {

    private static final double STARBOARD_RAMP_PER_TICK = 0.25;
    private static final double VERTICAL_AVOID_RAMP_PER_TICK = 1.50;

    private final StationRegistry stationRegistry;
    private final TrafficController trafficController;
    private final LogisticsEventBus eventBus;
    private final FreightCostPipeline costPipeline;
    private final RoutePlannerRegistry routePlanners;
    private final Map<UUID, TransitRecord> activeTransits = new LinkedHashMap<>();
    private final Map<BlockPos3i, List<UUID>> pendingArrivals = new LinkedHashMap<>();
    private int nextLaneSlot = 0;
    private volatile String lastCancellationReason = "";

    /**
     * Detailed cargo unload result reported by {@link TransitWorldBridge#tryUnloadDetailedAtTarget}
     * for populating {@link CargoUnloadEvent}.
     *
     * @param completed          {@code true} when unloading finished
     * @param acceptedItemCount  items transferred into target station/containers during this attempt
     * @param remainingItemCount items still remaining in vehicle inventory
     */
    public record UnloadReport(boolean completed, int acceptedItemCount, int remainingItemCount) {
        public UnloadReport {
            acceptedItemCount = Math.max(0, acceptedItemCount);
            remainingItemCount = Math.max(0, remainingItemCount);
        }
    }

    /**
     * Platform callback bridge invoked during {@link #tick(TransitWorldBridge)}.
     */
    public interface TransitWorldBridge {

        /**
         * Returns {@code true} if the chunk {@code (chunkX, chunkZ)} is currently loaded and ticking.
         *
         * @param chunkX chunk X coordinate
         * @param chunkZ chunk Z coordinate
         * @return {@code true} if loaded
         */
        boolean isChunkLoaded(int chunkX, int chunkZ);

        /** False preserves the flight and reservation when an addon stack cannot be decoded. */
        default boolean vehicleAvailable(TransitRecord flight) { return true; }

        /** Resolves the original launch world for a rift return without loading any chunks. */
        default VirtualTransitEngine riftEngine(String dimension) {
            return null;
        }

        /** Only the launch column is outside the dimension owning the transit. */
        default boolean isRiftAscentLoaded(TransitRecord flight) {
            return false;
        }

        /** Remove the departure entity before attempting to materialize at the exit. */
        default void crossRift(TransitRecord flight) {
        }

        /**
         * Attempts to unload cargo from an arrived vehicle into its target station's adjacent
         * containers and internal buffer. Only invoked when the target station chunk is loaded.
         *
         * @param transit arrived transit record
         * @return {@code true} when unloading has finished (or cargo is empty); {@code false} to retry next tick
         */
        boolean tryUnloadAtTarget(TransitRecord transit);

        /**
         * Detailed variant of {@link #tryUnloadAtTarget(TransitRecord)} allowing platform adapters
         * to report exact accepted and remaining item counts into {@link CargoUnloadEvent}.
         * Defaults to delegating to {@link #tryUnloadAtTarget(TransitRecord)} with zero item counts.
         *
         * @param transit arrived transit record
         * @return detailed unload report
         */
        default UnloadReport tryUnloadDetailedAtTarget(TransitRecord transit) {
            return new UnloadReport(tryUnloadAtTarget(transit), 0, 0);
        }

        /**
         * Attempts to debit target-side return flight energy ({@code returnCost}) from the target
         * station's FE buffer or single-use battery slot using the target station's priority setting.
         * Only invoked for auto-return vehicles with {@code returnPrepaid == false} when the target chunk is loaded.
         *
         * @param transit    waiting transit record
         * @param returnCost required return leg energy cost
         * @return {@code true} if target station paid the full cost; {@code false} if insufficient energy
         */
        boolean tryPayReturnAtTarget(TransitRecord transit, EnergyCost returnCost);

        /**
         * Returns an optional {@link WaterGrid} for loaded-chunk waterway width queries
         * (used for boat starboard offset on wide channels). May return {@code null}.
         *
         * @return water grid or {@code null}
         */
        default WaterGrid waterGrid() {
            return null;
        }

        /**
         * Returns an optional {@link AirspaceRouter.HeightSampler} used when planning return drone routes.
         * May return {@code null}.
         *
         * @return height sampler or {@code null}
         */
        default AirspaceRouter.HeightSampler heightSampler() {
            return null;
        }

        /**
         * Returns {@code true} if a station block entity of {@code expectedType} still physically exists
         * at {@code pos}. Only invoked when {@link #isChunkLoaded(int, int)} is {@code true} for {@code pos}.
         * Defaults to {@code true} for pure simulation tests that do not destroy stations mid-flight.
         *
         * @param pos          station block position
         * @param expectedType expected station type
         * @return {@code true} if the station still exists in the world
         */
        default boolean isStationPresent(BlockPos3i pos, StationType expectedType) {
            return true;
        }
    }

    /**
     * Per-tick report summarizing entity materialization, synchronization, dematerialization,
     * arrival, return takeoff, and completion events for platform adapters.
     *
     * @param toMaterialize   transits entering a loaded chunk requiring physical entity spawning/binding
     * @param toDematerialize transits leaving loaded chunks (without a seated player) to despawn cleanly
     * @param toSync          transits whose physical entity is loaded and should be synced to {@code currentPos}/{@code yaw}
     * @param newlyArrived    transits that arrived at their target station this tick
     * @param returnDeparted  transits that departed on their return leg this tick
     * @param completed       transits that completed their full journey this tick (removed from active map)
     * @param dirty           {@code true} if persisted SavedData state changed this tick
     */
    public record TickReport(
            List<TransitRecord> toMaterialize,
            List<TransitRecord> toDematerialize,
            List<TransitRecord> toSync,
            List<TransitRecord> newlyArrived,
            List<TransitRecord> returnDeparted,
            List<TransitRecord> completed,
            boolean dirty
    ) {
        /** Compact constructor ensuring immutable lists. */
        public TickReport {
            toMaterialize = List.copyOf(toMaterialize);
            toDematerialize = List.copyOf(toDematerialize);
            toSync = List.copyOf(toSync);
            newlyArrived = List.copyOf(newlyArrived);
            returnDeparted = List.copyOf(returnDeparted);
            completed = List.copyOf(completed);
        }
    }

    /**
     * Request parameters for validating and dispatching an Electric Smart Cargo Boat from a Smart Port.
     *
     * @param transitId          unique transit ID (if {@code null}, a random UUID is generated)
     * @param originPos          origin Smart Port position
     * @param targetPos          configured target Smart Port position
     * @param autoReturn         whether the boat should automatically return after unloading (doubles cost)
     * @param redstoneTriggered  whether the dispatch trigger (redstone or manual button) is active
     * @param hasDockedBoat      whether an idle Electric Smart Cargo Boat is docked at origin
     * @param hasPrelaunchRider  whether a player seated themselves in the boat before launch
     * @param upgrades           installed machine upgrades at origin Smart Port
     * @param availableFe        current stored FE at origin Smart Port
     * @param availableBatteries current single-use battery count at origin Smart Port
     * @param energyPriority     origin Smart Port's energy priority toggle
     * @param waterGrid          water grid for connectivity search (may be {@code null} if {@code cachedWaypoints} supplied)
     * @param cachedWaypoints    optional pre-validated water waypoints (skips A* when non-empty)
     */
    public record BoatDispatchRequest(
            UUID transitId,
            BlockPos3i originPos,
            BlockPos3i targetPos,
            boolean autoReturn,
            boolean redstoneTriggered,
            boolean hasDockedBoat,
            boolean hasPrelaunchRider,
            UpgradeSummary upgrades,
            double availableFe,
            int availableBatteries,
            EnergyPriority energyPriority,
            WaterGrid waterGrid,
            List<Vec3d> cachedWaypoints
    ) {
    }

    /**
     * Request parameters for validating and dispatching a Standard or Heavy Transport Drone from a Cargo Station.
     *
     * @param transitId          unique transit ID (if {@code null}, a random UUID is generated)
     * @param vehicleKind        {@link VehicleKind#STANDARD_DRONE} or {@link VehicleKind#HEAVY_DRONE}
     * @param originPos          origin Cargo Station position
     * @param originBay          origin drone bay slot ({@code 0..5}) holding the departing drone, or {@code -1} if none
     * @param targetPos          configured target Cargo Station position
     * @param autoReturn         whether the drone should automatically return (target pays return leg)
     * @param redstoneTriggered  whether the dispatch trigger (redstone or manual button) is active
     * @param rfChip             installed RF chip tier at origin Cargo Station
     * @param upgrades           installed machine upgrades at origin Cargo Station
     * @param availableFe        current stored FE at origin Cargo Station
     * @param availableBatteries current single-use battery count at origin Cargo Station
     * @param energyPriority     origin Cargo Station's energy priority toggle
     * @param heightSampler      optional terrain height sampler for obstacle clearance
     * @param vehicleId          authoritative vehicle catalog ID, empty for legacy built-in requests
     * @param vehicleTag         opaque serialized item payload, empty for legacy requests
     */
    public record DroneDispatchRequest(
            UUID transitId,
            VehicleKind vehicleKind,
            BlockPos3i originPos,
            int originBay,
            BlockPos3i targetPos,
            boolean autoReturn,
            boolean redstoneTriggered,
            RfChipTier rfChip,
            UpgradeSummary upgrades,
            double availableFe,
            int availableBatteries,
            EnergyPriority energyPriority,
            AirspaceRouter.HeightSampler heightSampler,
            String vehicleId,
            String vehicleTag
    ) {
        /** Compatibility entry point for callers dispatching a built-in model. */
        public DroneDispatchRequest(UUID transitId, VehicleKind vehicleKind, BlockPos3i originPos,
                int originBay, BlockPos3i targetPos, boolean autoReturn, boolean redstoneTriggered,
                RfChipTier rfChip, UpgradeSummary upgrades, double availableFe, int availableBatteries,
                EnergyPriority energyPriority, AirspaceRouter.HeightSampler heightSampler) {
            this(transitId, vehicleKind, originPos, originBay, targetPos, autoReturn, redstoneTriggered,
                    rfChip, upgrades, availableFe, availableBatteries, energyPriority, heightSampler, "", "");
        }
    }

    /**
     * Outcome of a validated boat or drone dispatch request.
     *
     * @param transit created and registered {@link TransitRecord} on success, or {@code null} on failure
     * @param payment resolved {@link PaymentPlan} the caller must debit from origin station on success, or {@code null}
     * @param failure {@link DispatchFailure} reason on failure, or {@code null} on success
     */
    public record DispatchResult(TransitRecord transit, PaymentPlan payment, DispatchFailure failure) {

        /** @return {@code true} if dispatch succeeded */
        public boolean isSuccess() {
            return transit != null && failure == null;
        }

        /**
         * Creates a successful dispatch result.
         *
         * @param transit registered transit record
         * @param payment payment plan to debit at origin
         * @return successful result
         */
        public static DispatchResult ok(TransitRecord transit, PaymentPlan payment) {
            return new DispatchResult(
                    Objects.requireNonNull(transit, "transit"),
                    Objects.requireNonNull(payment, "payment"),
                    null
            );
        }

        /**
         * Creates a failed dispatch result.
         *
         * @param failure reason dispatch was rejected
         * @return failed result
         */
        public static DispatchResult fail(DispatchFailure failure) {
            return new DispatchResult(null, null, Objects.requireNonNull(failure, "failure"));
        }
    }

    /**
     * Creates a {@link VirtualTransitEngine} backed by the given {@link StationRegistry}
     * and default {@link TrafficController}.
     *
     * @param stationRegistry dimension station registry
     */
    public VirtualTransitEngine(StationRegistry stationRegistry) {
        this(stationRegistry, new TrafficController());
    }

    /**
     * Creates a {@link VirtualTransitEngine} with explicit registry and traffic controller,
     * consulting {@link TransiteraApi}'s global event bus, cost pipeline, and route planner registry.
     *
     * @param stationRegistry   dimension station registry
     * @param trafficController collision-avoidance controller
     */
    public VirtualTransitEngine(StationRegistry stationRegistry, TrafficController trafficController) {
        this(stationRegistry, trafficController, null, null, null);
    }

    /**
     * Creates a {@link VirtualTransitEngine} with explicit hooks (any {@code null} extension
     * registry/bus parameter delegates dynamically to {@link TransiteraApi}).
     *
     * @param stationRegistry   dimension station registry
     * @param trafficController collision-avoidance controller
     * @param eventBus          lifecycle event bus (nullable -> {@link TransiteraApi#events()})
     * @param costPipeline      freight cost pipeline (nullable -> {@link TransiteraApi#costPipeline()})
     * @param routePlanners     route planner registry (nullable -> {@link TransiteraApi#routes()})
     */
    public VirtualTransitEngine(
            StationRegistry stationRegistry,
            TrafficController trafficController,
            LogisticsEventBus eventBus,
            FreightCostPipeline costPipeline,
            RoutePlannerRegistry routePlanners
    ) {
        this.stationRegistry = Objects.requireNonNull(stationRegistry, "stationRegistry");
        this.trafficController = Objects.requireNonNull(trafficController, "trafficController");
        this.eventBus = eventBus;
        this.costPipeline = costPipeline;
        this.routePlanners = routePlanners;
    }

    private LogisticsEventBus activeEventBus() {
        return eventBus != null ? eventBus : TransiteraApi.events();
    }

    private FreightCostPipeline activeCostPipeline() {
        return costPipeline != null ? costPipeline : TransiteraApi.costPipeline();
    }

    private RoutePlannerRegistry activeRoutePlanners() {
        return routePlanners != null ? routePlanners : TransiteraApi.routes();
    }

    /**
     * Returns the custom cancellation reason string produced by the most recent vetoed
     * {@link DispatchEvent.Pre}, or empty string if the last dispatch was not vetoed.
     */
    public String lastCancellationReason() {
        return lastCancellationReason;
    }

    /**
     * Returns the {@link StationRegistry} associated with this engine.
     *
     * @return station registry
     */
    public StationRegistry stationRegistry() {
        return stationRegistry;
    }

    /**
     * Returns the {@link TrafficController} used for boat and drone collision avoidance.
     *
     * @return traffic controller
     */
    public TrafficController trafficController() {
        return trafficController;
    }

    /**
     * Enforces the critical boarding rule: players may board an Electric Smart Cargo Boat ONLY
     * when it is docked/idle (either {@code record == null} or not currently moving in transit).
     * Attempting to board while {@link TransitPhase#EN_ROUTE_OUTBOUND} or
     * {@link TransitPhase#EN_ROUTE_RETURN} returns {@code false}.
     *
     * @param record active transit record associated with the boat, or {@code null} if docked/idle
     * @return {@code true} if boarding is allowed
     */
    public static boolean canPlayerBoard(TransitRecord record) {
        if (record == null) {
            return true;
        }
        return record.canPlayerBoard();
    }

    /**
     * Validates all Smart Port dispatch conditions (target existence, redstone, docked boat,
     * water connectivity, pre-dispatch event hooks, non-hybrid energy payment) and registers the
     * active boat transit.
     *
     * @param req boat dispatch request
     * @return dispatch outcome containing the active {@link TransitRecord} and {@link PaymentPlan}, or failure reason
     */
    public DispatchResult dispatchBoat(BoatDispatchRequest req) {
        return dispatchBoat(req, false);
    }

    /**
     * Validates and dispatches an Electric Smart Cargo Boat, tagging lifecycle events with
     * {@code remoteTriggered}.
     *
     * @param req             boat dispatch request
     * @param remoteTriggered {@code true} if triggered remotely (Operation Terminal / API)
     * @return dispatch outcome
     */
    public DispatchResult dispatchBoat(BoatDispatchRequest req, boolean remoteTriggered) {
        Objects.requireNonNull(req, "req");
        lastCancellationReason = "";
        if (req.targetPos() == null) {
            return DispatchResult.fail(DispatchFailure.NO_TARGET);
        }
        if (req.originPos().equals(req.targetPos())) {
            return DispatchResult.fail(DispatchFailure.SAME_STATION);
        }
        Optional<StationEntry> originOpt = stationRegistry.get(req.originPos());
        Optional<StationEntry> targetOpt = stationRegistry.get(req.targetPos());
        if (targetOpt.isEmpty() || targetOpt.get().type() != StationType.SMART_PORT) {
            return DispatchResult.fail(DispatchFailure.TARGET_NOT_FOUND);
        }
        if (!req.redstoneTriggered()) {
            return DispatchResult.fail(DispatchFailure.REDSTONE_INACTIVE);
        }
        if (!req.hasDockedBoat()) {
            return DispatchResult.fail(DispatchFailure.NO_VEHICLE);
        }

        String dimId = stationRegistry.dimensionId();
        VehicleSpec boatSpec = TransiteraApi.vehicles().fromVehicleKind(VehicleKind.ELECTRIC_CARGO_BOAT);

        List<Vec3d> waypoints;
        if (req.cachedWaypoints() != null && !req.cachedWaypoints().isEmpty()) {
            waypoints = req.cachedWaypoints();
        } else {
            BlockPos3i originBerth = originOpt.map(StationEntry::waterBerthPos).orElse(null);
            BlockPos3i targetBerth = targetOpt.get().waterBerthPos();
            RoutePlanner.RouteRequest routeReq = RoutePlanner.RouteRequest.forBoat(
                    dimId,
                    boatSpec.vehicleId(),
                    req.originPos(),
                    req.targetPos(),
                    originBerth,
                    targetBerth,
                    req.waterGrid(),
                    false
            );
            RoutePlanner.RoutePlanResult plan = activeRoutePlanners().planRoute(routeReq);
            if (!plan.success()) {
                return DispatchResult.fail(
                        plan.failure() != null ? plan.failure() : DispatchFailure.WATER_DISCONNECTED);
            }
            waypoints = plan.waypoints();
        }

        FreightCostContext costContext = FreightCostContext.builder(boatSpec)
                .dimensionId(dimId)
                .endpoints(req.originPos(), req.targetPos())
                .autoReturn(req.autoReturn())
                .remoteTriggered(remoteTriggered)
                .build();
        EnergyCost computedCost = EnergyCostCalculator.boatCost(req.autoReturn(), costContext, activeCostPipeline());

        UpgradeSummary upgrades = req.upgrades() == null ? UpgradeSummary.EMPTY : req.upgrades();
        double computedSpeed = boatSpec.baseSpeed()
                * upgrades.speedMultiplier()
                * TransiteraApi.config().speedMultiplier();

        DispatchEvent.Pre pre = activeEventBus().post(new DispatchEvent.Pre(
                dimId,
                req.originPos(),
                req.targetPos(),
                boatSpec.vehicleId(),
                VehicleKind.ELECTRIC_CARGO_BOAT,
                req.autoReturn(),
                remoteTriggered,
                computedCost,
                computedSpeed
        ));
        if (pre.isCancelled()) {
            lastCancellationReason = pre.cancellationReason();
            return DispatchResult.fail(
                    pre.failureOverride() != null ? pre.failureOverride() : DispatchFailure.EVENT_CANCELLED);
        }

        EnergyPriority priority = req.energyPriority() == null ? EnergyPriority.FE_FIRST : req.energyPriority();
        PaymentPlan payment = EnergyCostCalculator.resolvePayment(
                pre.cost(),
                req.availableFe(),
                req.availableBatteries(),
                priority
        );
        if (!payment.isPayable()) {
            return DispatchResult.fail(DispatchFailure.INSUFFICIENT_ENERGY);
        }

        UUID id = req.transitId() != null ? req.transitId() : UUID.randomUUID();
        TransitRecord record = new TransitRecord(
                id,
                VehicleKind.ELECTRIC_CARGO_BOAT,
                req.originPos(),
                req.targetPos(),
                -1,
                -1,
                req.autoReturn(),
                req.autoReturn(), // round-trip boats prepay return at origin
                waypoints,
                pre.speed(),
                req.hasPrelaunchRider(),
                0,
                0
        );
        registerTransit(record);
        activeEventBus().post(new DispatchEvent.Post(dimId, record, payment, remoteTriggered));
        return DispatchResult.ok(record, payment);
    }

    /**
     * Validates all Cargo Station dispatch conditions (drone kind, RF chip & range, target existence,
     * redstone, idle drone, pre-dispatch event hooks, non-hybrid energy payment, atomic target bay
     * reservation), plans a stratified VTOL route, and registers the active drone transit.
     *
     * @param req drone dispatch request
     * @return dispatch outcome containing the active {@link TransitRecord} and {@link PaymentPlan}, or failure reason
     */
    public DispatchResult dispatchDrone(DroneDispatchRequest req) {
        return dispatchDrone(req, null, false);
    }

    /**
     * Validates and dispatches a drone with an optional open {@link RfChipSpec} (supporting custom
     * Tier IV+ / unlimited / discounted chips) and {@code remoteTriggered} marker.
     *
     * @param req             drone dispatch request
     * @param customChip      optional explicit {@link RfChipSpec} (null resolves from {@code req.rfChip()})
     * @param remoteTriggered {@code true} if triggered remotely (Operation Terminal / API)
     * @return dispatch outcome
     */
    public DispatchResult dispatchDrone(
            DroneDispatchRequest req,
            RfChipSpec customChip,
            boolean remoteTriggered
    ) {
        return dispatchDrone(req, customChip, remoteTriggered, this);
    }

    /**
     * Dispatches from this engine to the landing engine. Keeping the flight and its cargo at the
     * reserved bay's end of each leg lets the normal save loader reconstruct reservations locally.
     */
    public DispatchResult dispatchDrone(
            DroneDispatchRequest req, RfChipSpec customChip, boolean remoteTriggered,
            VirtualTransitEngine landing
    ) {
        Objects.requireNonNull(req, "req");
        lastCancellationReason = "";
        if (req.vehicleKind() == null || !req.vehicleKind().isDrone()) {
            return DispatchResult.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
        }

        RfChipSpec effectiveChip = customChip != null
                ? customChip
                : TransiteraApi.rfChips().fromTier(req.rfChip()).orElse(null);
        if (effectiveChip == null) {
            return DispatchResult.fail(DispatchFailure.NO_RF_CHIP);
        }
        if (req.targetPos() == null) {
            return DispatchResult.fail(DispatchFailure.NO_TARGET);
        }
        UpgradeSummary upgrades = req.upgrades() == null ? UpgradeSummary.EMPTY : req.upgrades();
        boolean rift = landing != this;
        if (rift && upgrades.dimensionRiftCount() == 0) {
            return DispatchResult.fail(DispatchFailure.NO_DIMENSION_RIFT);
        }
        if (landing == null || (rift && stationRegistry.dimensionId().equals(landing.stationRegistry.dimensionId()))) {
            return DispatchResult.fail(DispatchFailure.TARGET_NOT_FOUND);
        }
        if (!rift) {
            effectiveChip = upgrades.amplify(effectiveChip);
        }
        if (!rift && req.originPos().equals(req.targetPos())) {
            return DispatchResult.fail(DispatchFailure.SAME_STATION);
        }
        Optional<StationEntry> targetOpt = landing.stationRegistry.get(req.targetPos());
        StationType sourceType = stationRegistry.get(req.originPos()).map(StationEntry::type)
                .orElse(StationType.CARGO_STATION);
        if (!sourceType.isDroneStation() || targetOpt.isEmpty() || targetOpt.get().type() != sourceType) {
            return DispatchResult.fail(DispatchFailure.TARGET_NOT_FOUND);
        }
        if (!req.redstoneTriggered()) {
            return DispatchResult.fail(DispatchFailure.REDSTONE_INACTIVE);
        }
        if (req.originBay() < 0 || req.originBay() >= LogisticsConstants.CARGO_STATION_DRONE_BAYS) {
            return DispatchResult.fail(DispatchFailure.NO_VEHICLE);
        }

        String dimId = stationRegistry.dimensionId();
        String requestedId = req.vehicleId() == null || req.vehicleId().isBlank()
                ? VehicleSpecRegistry.vehicleIdFor(req.vehicleKind()) : req.vehicleId();
        VehicleSpec droneSpec = TransiteraApi.vehicles().get(requestedId).orElse(null);
        if (droneSpec == null || !droneSpec.airborne()
                || !LogisticsConstants.CARGO_STATION_ID.equals(droneSpec.stationTypeId())) {
            return DispatchResult.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
        }
        int distance = rift ? LogisticsConstants.DRONE_RANGE_BAND_3 : req.originPos().manhattanDistance(req.targetPos());
        FreightCostContext costContext = FreightCostContext.builder(droneSpec)
                .dimensionId(dimId)
                .endpoints(req.originPos(), req.targetPos())
                .manhattanDistance(distance)
                .metadata("trera:target_dimension", rift ? landing.stationRegistry.dimensionId() : null)
                .rfChip(effectiveChip)
                .autoReturn(req.autoReturn())
                .remoteTriggered(remoteTriggered)
                .build();

        EnergyCostCalculator.CostCalculation calc = rift
                ? EnergyCostCalculator.CostCalculation.ok(EnergyCostCalculator.riftCost(costContext, activeCostPipeline()))
                : EnergyCostCalculator.droneCost(droneSpec, distance, effectiveChip, costContext, activeCostPipeline());
        if (!calc.isValid()) {
            return DispatchResult.fail(calc.failure());
        }

        double computedSpeed = droneSpec.baseSpeed()
                * upgrades.speedMultiplier()
                * TransiteraApi.config().speedMultiplier();

        DispatchEvent.Pre pre = activeEventBus().post(new DispatchEvent.Pre(
                dimId,
                req.originPos(),
                req.targetPos(),
                droneSpec.vehicleId(),
                req.vehicleKind(),
                req.autoReturn(),
                remoteTriggered,
                calc.cost(),
                computedSpeed
        ));
        if (pre.isCancelled()) {
            lastCancellationReason = pre.cancellationReason();
            return DispatchResult.fail(
                    pre.failureOverride() != null ? pre.failureOverride() : DispatchFailure.EVENT_CANCELLED);
        }

        EnergyPriority priority = req.energyPriority() == null ? EnergyPriority.FE_FIRST : req.energyPriority();
        PaymentPlan payment = EnergyCostCalculator.resolvePayment(
                pre.cost(),
                req.availableFe(),
                req.availableBatteries(),
                priority
        );
        if (!payment.isPayable()) {
            return DispatchResult.fail(DispatchFailure.INSUFFICIENT_ENERGY);
        }

        UUID id = req.transitId() != null ? req.transitId() : UUID.randomUUID();
        OptionalInt reservedBay = landing.stationRegistry.tryReserveBay(req.targetPos(), id);
        if (reservedBay.isEmpty()) {
            return DispatchResult.fail(DispatchFailure.TARGET_BAY_FULL);
        }

        int laneSlot = nextLaneSlot++;
        RoutePlanner.RouteRequest routeReq = RoutePlanner.RouteRequest.forDrone(
                dimId,
                droneSpec.vehicleId(),
                req.vehicleKind(),
                req.originPos(),
                req.originBay(),
                req.targetPos(),
                reservedBay.getAsInt(),
                laneSlot,
                0,
                req.heightSampler(),
                false
        );
        RoutePlanner.RoutePlanResult plan = rift
                ? RoutePlanner.RoutePlanResult.ok(DroneFlight.riftPath(
                        req.originPos(), req.originBay(), req.targetPos(), reservedBay.getAsInt()))
                : activeRoutePlanners().planRoute(routeReq);
        if (!plan.success()) {
            landing.stationRegistry.releaseBayReservation(req.targetPos(), id);
            return DispatchResult.fail(
                    plan.failure() != null ? plan.failure() : DispatchFailure.TARGET_NOT_FOUND);
        }

        TransitRecord record = new TransitRecord(
                id,
                req.vehicleKind(),
                req.originPos(),
                req.targetPos(),
                req.originBay(),
                reservedBay.getAsInt(),
                req.autoReturn(),
                false, // drone auto-return is paid separately by target station
                plan.waypoints(),
                pre.speed(),
                false,
                laneSlot,
                plan.maxObstacleY()
        );
        record.bindVehicle(droneSpec.vehicleId(), req.vehicleTag() == null ? "" : req.vehicleTag());
        if (rift) {
            record.setRiftDeparture(dimId);
        }
        landing.registerTransit(record);
        activeEventBus().post(new DispatchEvent.Post(dimId, record, payment, remoteTriggered));
        return DispatchResult.ok(record, payment);
    }

    /**
     * Registers a pre-constructed {@link TransitRecord} directly into the active simulation.
     *
     * @param record transit record to track
     */
    public void registerTransit(TransitRecord record) {
        Objects.requireNonNull(record, "record");
        activeTransits.put(record.id(), record);
        if (record.phase() == TransitPhase.ARRIVED_UNLOADING) {
            enqueuePendingArrival(record.targetPos(), record.id());
        }
    }

    /**
     * Cancels and removes an active transit, releasing any drone bay reservations it held and
     * firing {@link TransitCancelEvent} with {@link TransitCancelEvent.CancelReason#API}.
     *
     * @param transitId transit UUID
     * @return {@code true} if the transit existed and was removed
     */
    public boolean cancelTransit(UUID transitId) {
        return cancelTransit(transitId, TransitCancelEvent.CancelReason.API, "");
    }

    /**
     * Cancels and removes an active transit with an explicit {@link TransitCancelEvent.CancelReason}
     * and optional diagnostic detail.
     *
     * @param transitId transit UUID
     * @param reason    structured cancellation reason
     * @param detail    optional diagnostic message
     * @return {@code true} if the transit existed and was removed
     */
    public boolean cancelTransit(
            UUID transitId,
            TransitCancelEvent.CancelReason reason,
            String detail
    ) {
        Objects.requireNonNull(transitId, "transitId");
        Objects.requireNonNull(reason, "reason");
        TransitRecord removed = activeTransits.remove(transitId);
        if (removed == null) {
            return false;
        }
        removePendingArrival(removed.targetPos(), transitId);
        removePendingArrival(removed.originPos(), transitId);
        stationRegistry.releaseBayReservation(removed.targetPos(), transitId);
        stationRegistry.releaseBayReservation(removed.originPos(), transitId);
        activeEventBus().post(new TransitCancelEvent(stationRegistry.dimensionId(), removed, reason, detail));
        return true;
    }

    /**
     * Looks up an active transit by UUID.
     *
     * @param id transit UUID
     * @return active transit record if present
     */
    public Optional<TransitRecord> getTransit(UUID id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(activeTransits.get(id));
    }

    /**
     * Returns an unmodifiable view of all currently active transits.
     *
     * @return active transits
     */
    public Collection<TransitRecord> activeTransits() {
        return Collections.unmodifiableCollection(activeTransits.values());
    }

    /**
     * Returns all transits currently queued in {@link TransitPhase#ARRIVED_UNLOADING} at {@code stationPos}
     * (e.g. waiting for an unloaded target chunk to load).
     *
     * @param stationPos target station position
     * @return list of pending arrival transit records
     */
    public List<TransitRecord> pendingArrivalsAt(BlockPos3i stationPos) {
        Objects.requireNonNull(stationPos, "stationPos");
        List<UUID> ids = pendingArrivals.get(stationPos);
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<TransitRecord> result = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            TransitRecord rec = activeTransits.get(id);
            if (rec != null) {
                result.add(rec);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Advances all active transits by one server tick, performing collision avoidance,
     * unloaded-chunk movement, entity materialization/dematerialization transitions,
     * unloading at loaded target stations, and automatic return departures.
     *
     * @param bridge platform world callback bridge
     * @return per-tick {@link TickReport}
     */
    public TickReport tick(TransitWorldBridge bridge) {
        Objects.requireNonNull(bridge, "bridge");

        List<TransitRecord> toMaterialize = new ArrayList<>();
        List<TransitRecord> toDematerialize = new ArrayList<>();
        List<TransitRecord> toSync = new ArrayList<>();
        List<TransitRecord> newlyArrived = new ArrayList<>();
        List<TransitRecord> returnDeparted = new ArrayList<>();
        List<TransitRecord> completed = new ArrayList<>();
        boolean dirty = false;

        WaterGrid waterGrid = bridge.waterGrid();

        // Snapshot iteration list so completed transits can be removed cleanly after ticking
        List<TransitRecord> currentList = new ArrayList<>(activeTransits.values());
        List<UUID> completedIds = new ArrayList<>();

        for (TransitRecord record : currentList) {
            if (record.vehicleKind().isDrone() && (!bridge.vehicleAvailable(record)
                    || TransiteraApi.vehicles().get(record.vehicleId()).filter(VehicleSpec::airborne).isEmpty())) {
                continue;
            }
            switch (record.phase()) {
                case EN_ROUTE_OUTBOUND, EN_ROUTE_RETURN -> {
                    dirty = true;
                    boolean arrived = record.isRift() && record.waypointIndex() < 3
                            ? DroneFlight.tickRift(record, bridge)
                            : tickMovingTransit(record, currentList, waterGrid);
                    if (arrived) {
                        if (record.phase() == TransitPhase.EN_ROUTE_OUTBOUND) {
                            record.setPhase(TransitPhase.ARRIVED_UNLOADING);
                            record.setTicksWaiting(0);
                            enqueuePendingArrival(record.targetPos(), record.id());
                            newlyArrived.add(record);
                            activeEventBus().post(new TransitArrivalEvent(
                                    stationRegistry.dimensionId(), record, record.targetPos()));
                            // Attempt immediate unloading if target chunk is already loaded
                            if (processArrivalUnloading(record, bridge, returnDeparted)) {
                                completedIds.add(record.id());
                                completed.add(record);
                            } else {
                                updateChunkMaterialization(record, bridge, toMaterialize, toDematerialize, toSync);
                            }
                        } else {
                            // Reached origin on return leg: wait for origin chunk to be loaded before redocking
                            if (bridge.isChunkLoaded(record.originPos().chunkX(), record.originPos().chunkZ())) {
                                if (record.vehicleKind().isDrone()) {
                                    stationRegistry.releaseBayReservation(record.originPos(), record.id());
                                }
                                removePendingArrival(record.originPos(), record.id());
                                record.setPhase(TransitPhase.COMPLETED);
                                record.setVerticalAvoidanceOffset(0.0);
                                record.setLateralStarboardOffset(0.0);
                                completedIds.add(record.id());
                                completed.add(record);
                                activeEventBus().post(new TransitCompleteEvent(
                                        stationRegistry.dimensionId(), record, record.originPos(), false));
                            } else {
                                enqueuePendingArrival(record.originPos(), record.id());
                                record.incrementTicksWaiting();
                                updateChunkMaterialization(record, bridge, toMaterialize, toDematerialize, toSync);
                            }
                        }
                    } else {
                        updateChunkMaterialization(record, bridge, toMaterialize, toDematerialize, toSync);
                    }
                }
                case ARRIVED_UNLOADING -> {
                    if (processArrivalUnloading(record, bridge, returnDeparted)) {
                        dirty = true;
                        completedIds.add(record.id());
                        completed.add(record);
                    } else {
                        if (record.phase() != TransitPhase.ARRIVED_UNLOADING) {
                            dirty = true;
                        } else {
                            record.incrementTicksWaiting();
                        }
                        updateChunkMaterialization(record, bridge, toMaterialize, toDematerialize, toSync);
                    }
                }
                case WAITING_RETURN_ENERGY -> {
                    boolean departed = processWaitingReturn(record, bridge, returnDeparted);
                    if (record.phase() == TransitPhase.COMPLETED) {
                        dirty = true;
                        completedIds.add(record.id());
                        completed.add(record);
                    } else {
                        if (departed) {
                            dirty = true;
                        } else {
                            record.incrementTicksWaiting();
                        }
                        updateChunkMaterialization(record, bridge, toMaterialize, toDematerialize, toSync);
                    }
                }
                case COMPLETED -> {
                    completedIds.add(record.id());
                    completed.add(record);
                }
            }
        }

        for (UUID id : completedIds) {
            TransitRecord rec = activeTransits.remove(id);
            if (rec != null) {
                removePendingArrival(rec.targetPos(), id);
                removePendingArrival(rec.originPos(), id);
            }
        }

        return new TickReport(
                toMaterialize,
                toDematerialize,
                toSync,
                newlyArrived,
                returnDeparted,
                completed,
                dirty
        );
    }

    /**
     * Captures immutable persistence snapshots of every active transit in deterministic order.
     *
     * @return immutable list of {@link TransitSnapshot}
     */
    public List<TransitSnapshot> captureSnapshots() {
        List<TransitSnapshot> snapshots = new ArrayList<>(activeTransits.size());
        for (TransitRecord record : activeTransits.values()) {
            snapshots.add(record.toSnapshot());
        }
        return List.copyOf(snapshots);
    }

    /**
     * Replaces active engine state from persisted {@link TransitSnapshot} entries and reconciles
     * drone bay reservations in the associated {@link StationRegistry}.
     *
     * @param snapshots persisted snapshots loaded from SavedData
     */
    public void loadSnapshots(Collection<TransitSnapshot> snapshots) {
        Objects.requireNonNull(snapshots, "snapshots");
        activeTransits.clear();
        pendingArrivals.clear();
        int maxLane = 0;

        for (TransitSnapshot snapshot : snapshots) {
            if (snapshot.phase() == TransitPhase.COMPLETED) {
                continue;
            }
            TransitRecord record = TransitRecord.fromSnapshot(snapshot);
            activeTransits.put(record.id(), record);
            if (record.phase() == TransitPhase.ARRIVED_UNLOADING) {
                enqueuePendingArrival(record.targetPos(), record.id());
            } else if (record.phase() == TransitPhase.EN_ROUTE_RETURN
                    && record.waypointIndex() >= record.waypoints().size() - 1) {
                enqueuePendingArrival(record.originPos(), record.id());
            }
            maxLane = Math.max(maxLane, record.laneSlot() + 1);
        }
        nextLaneSlot = Math.max(nextLaneSlot, maxLane);
        stationRegistry.reconcileReservationsFromTransits(activeTransits.values());
    }

    private boolean tickMovingTransit(
            TransitRecord record,
            List<TransitRecord> allTransits,
            WaterGrid waterGrid
    ) {
        List<Vec3d> waypoints = record.waypoints();
        if (record.waypointIndex() >= waypoints.size() - 1) {
            return true;
        }

        TrafficController.TrafficDecision decision = trafficController.evaluate(record, allTransits, waterGrid);

        if (decision.yielding()) {
            record.incrementTicksWaiting();
        } else {
            record.setTicksWaiting(0);
        }

        // Smoothly adjust avoidance offsets every tick (even while holding for climb!)
        if (record.vehicleKind().isBoat()) {
            double nextStarboard = moveToward(
                    record.lateralStarboardOffset(),
                    decision.targetStarboardOffset(),
                    STARBOARD_RAMP_PER_TICK
            );
            record.setLateralStarboardOffset(nextStarboard);
            record.setVerticalAvoidanceOffset(0.0);
        } else {
            double nextVertical = moveToward(
                    record.verticalAvoidanceOffset(),
                    decision.targetVerticalOffset(),
                    VERTICAL_AVOID_RAMP_PER_TICK
            );
            record.setVerticalAvoidanceOffset(nextVertical);
            record.setLateralStarboardOffset(0.0);
        }

        double stepDistance = record.vehicleKind().isDrone() && waypoints.size() == 4
                ? DroneFlight.step(record, decision.speedFactor())
                : record.baseSpeed() * decision.speedFactor();

        if (stepDistance > 1e-9 && waypoints.size() >= 2) {
            double remaining = stepDistance;
            while (remaining > 1e-9 && record.waypointIndex() < waypoints.size() - 1) {
                Vec3d a = waypoints.get(record.waypointIndex());
                Vec3d b = waypoints.get(record.waypointIndex() + 1);
                double segLen = a.distanceTo(b);
                if (segLen < 1e-9) {
                    record.setWaypointIndex(record.waypointIndex() + 1);
                    record.setSegmentProgress(0.0);
                    record.setNominalPos(b);
                    continue;
                }

                double distAlong = record.segmentProgress() * segLen;
                double distLeft = segLen - distAlong;
                if (remaining >= distLeft) {
                    remaining -= distLeft;
                    record.setWaypointIndex(record.waypointIndex() + 1);
                    record.setSegmentProgress(0.0);
                    record.setNominalPos(b);
                    updateYawIfHorizontal(record, a, b);
                } else {
                    double newProgress = (distAlong + remaining) / segLen;
                    record.setSegmentProgress(newProgress);
                    record.setNominalPos(a.lerp(b, newProgress));
                    updateYawIfHorizontal(record, a, b);
                    remaining = 0.0;
                }
            }
        }

        boolean reachedEnd = record.waypointIndex() >= waypoints.size() - 1;
        if (reachedEnd) {
            Vec3d finalWp = waypoints.get(waypoints.size() - 1);
            record.setNominalPos(finalWp);
            record.setLateralStarboardOffset(0.0);
            record.setVerticalAvoidanceOffset(0.0);
            record.setCurrentPos(finalWp);
            return true;
        }

        // Compose simulated currentPos from nominalPos + active dynamic avoidance offsets
        if (record.vehicleKind().isBoat()) {
            Vec3d dir = record.currentHorizontalDirection();
            Vec3d right = WaterPathfinder.starboardUnitVector(dir);
            record.setCurrentPos(record.nominalPos().add(right.scale(record.lateralStarboardOffset())));
        } else {
            double fade = waypoints.size() == 4 ? DroneFlight.deployment(record) : 1;
            record.setCurrentPos(record.nominalPos().add(0.0, record.verticalAvoidanceOffset() * fade, 0.0));
        }
        return false;
    }

    /**
     * Handles {@link TransitPhase#ARRIVED_UNLOADING}. Returns {@code true} only if the transit reached {@link TransitPhase#COMPLETED}.
     */
    private boolean processArrivalUnloading(
            TransitRecord record,
            TransitWorldBridge bridge,
            List<TransitRecord> returnDeparted
    ) {
        BlockPos3i targetPos = record.targetPos();
        if (!bridge.isChunkLoaded(targetPos.chunkX(), targetPos.chunkZ())) {
            // Stay safely in ARRIVED_UNLOADING / pendingArrivals until target chunk loads
            return false;
        }

        String dimId = stationRegistry.dimensionId();
        UnloadReport unloadReport = bridge.tryUnloadDetailedAtTarget(record);
        if (unloadReport == null) {
            unloadReport = new UnloadReport(false, 0, 0);
        }
        activeEventBus().post(new CargoUnloadEvent(
                dimId,
                record,
                targetPos,
                unloadReport.acceptedItemCount(),
                unloadReport.remainingItemCount(),
                unloadReport.completed()
        ));
        if (!unloadReport.completed()) {
            return false;
        }

        removePendingArrival(targetPos, record.id());

        if (!record.autoReturn()) {
            if (record.vehicleKind().isDrone()) {
                stationRegistry.releaseBayReservation(targetPos, record.id());
            }
            record.setPhase(TransitPhase.COMPLETED);
            activeEventBus().post(new TransitCompleteEvent(dimId, record, targetPos, false));
            return true;
        }

        // Auto-return enabled
        if (record.returnPrepaid()) {
            EnergyCost zeroCost = new EnergyCost(0.0, 0);
            ReturnDepartEvent.Pre pre = activeEventBus().post(new ReturnDepartEvent.Pre(
                    dimId, record, targetPos, record.originPos(), true, zeroCost));
            if (pre.isCancelled()) {
                record.markReturnAborted();
                record.setPhase(TransitPhase.COMPLETED);
                activeEventBus().post(new TransitCompleteEvent(dimId, record, targetPos, true));
                return true;
            }
            startBoatReturnLeg(record);
            returnDeparted.add(record);
            activeEventBus().post(new ReturnDepartEvent.Post(
                    dimId, record, targetPos, record.originPos(), true, zeroCost));
            return false;
        }

        // Target-side payment required (standard & heavy drones, or non-prepaid return)
        StationType expectedTargetType = arrivalType(record);
        if (!bridge.isStationPresent(targetPos, expectedTargetType)
                || stationRegistry.get(targetPos).isEmpty()) {
            // Target station was broken/destroyed while vehicle was en route: abort return cleanly so
            // the vehicle never leaks or hovers forever waiting for a non-existent station to pay.
            if (record.vehicleKind().isDrone()) {
                stationRegistry.releaseBayReservation(targetPos, record.id());
            }
            record.markReturnAborted();
            record.setPhase(TransitPhase.COMPLETED);
            activeEventBus().post(new TransitCancelEvent(
                    dimId, record, TransitCancelEvent.CancelReason.STATION_BROKEN, "Target station missing"));
            activeEventBus().post(new TransitCompleteEvent(dimId, record, targetPos, true));
            return true;
        }

        record.setPhase(TransitPhase.WAITING_RETURN_ENERGY);
        record.setTicksWaiting(0);
        // Immediately check if target can pay & origin has free bay on arrival tick
        processWaitingReturn(record, bridge, returnDeparted);
        return record.phase() == TransitPhase.COMPLETED;
    }

    private StationType arrivalType(TransitRecord record) {
        if (!record.vehicleKind().isDrone()) return StationType.SMART_PORT;
        return stationRegistry.get(record.targetPos()).map(StationEntry::type)
                .filter(StationType::isDroneStation).orElse(StationType.CARGO_STATION);
    }

    private boolean processWaitingReturn(
            TransitRecord record,
            TransitWorldBridge bridge,
            List<TransitRecord> returnDeparted
    ) {
        BlockPos3i targetPos = record.targetPos();
        if (!bridge.isChunkLoaded(targetPos.chunkX(), targetPos.chunkZ())) {
            return false;
        }

        String dimId = stationRegistry.dimensionId();
        StationType expectedType = arrivalType(record);
        if (!bridge.isStationPresent(targetPos, expectedType)
                || stationRegistry.get(targetPos).isEmpty()) {
            // Target station was broken while vehicle was waiting for return energy
            if (record.vehicleKind().isDrone()) {
                stationRegistry.releaseBayReservation(targetPos, record.id());
            }
            record.markReturnAborted();
            record.setPhase(TransitPhase.COMPLETED);
            activeEventBus().post(new TransitCancelEvent(
                    dimId, record, TransitCancelEvent.CancelReason.STATION_BROKEN, "Target station missing"));
            activeEventBus().post(new TransitCompleteEvent(dimId, record, targetPos, true));
            return false;
        }

        if (record.vehicleKind().isDrone()) {
            // If origin station was destroyed/unregistered, dock cleanly at target station instead of
            // permanently locking a target bay in WAITING_RETURN_ENERGY.
            VirtualTransitEngine home = record.isRift() ? bridge.riftEngine(record.riftDeparture()) : this;
            boolean originGone = home == null || home.stationRegistry.get(record.originPos())
                    .filter(station -> station.type() == expectedType).isEmpty()
                    || (!record.isRift() && bridge.isChunkLoaded(record.originPos().chunkX(), record.originPos().chunkZ())
                    && !bridge.isStationPresent(record.originPos(), expectedType));
            if (originGone) {
                stationRegistry.releaseBayReservation(targetPos, record.id());
                record.markReturnAborted();
                record.setPhase(TransitPhase.COMPLETED);
                activeEventBus().post(new TransitCancelEvent(
                        dimId, record, TransitCancelEvent.CancelReason.STATION_BROKEN, "Origin station missing"));
                activeEventBus().post(new TransitCompleteEvent(dimId, record, targetPos, true));
                return false;
            }

            VehicleSpec droneSpec = TransiteraApi.vehicles().get(record.vehicleId()).orElse(null);
            if (droneSpec == null || !droneSpec.airborne()) return false;
            // First atomically reserve a free bay at the origin station before debiting target energy
            OptionalInt originReturnBay = home.stationRegistry.tryReserveBay(record.originPos(), record.id());
            if (originReturnBay.isEmpty()) {
                return false;
            }

            FreightCostContext returnCtx = FreightCostContext.builder(droneSpec)
                    .dimensionId(dimId)
                    .endpoints(targetPos, record.originPos())
                    .manhattanDistance(record.isRift() ? LogisticsConstants.DRONE_RANGE_BAND_3
                            : targetPos.manhattanDistance(record.originPos()))
                    .metadata("trera:target_dimension", record.isRift() ? record.riftDeparture() : null)
                    .autoReturn(true)
                    .returnLeg(true)
                    .build();
            EnergyCost baseReturnCost = record.isRift()
                    ? EnergyCostCalculator.riftCost(returnCtx, activeCostPipeline())
                    : EnergyCostCalculator.quoteCost(returnCtx, activeCostPipeline());
            ReturnDepartEvent.Pre pre = activeEventBus().post(new ReturnDepartEvent.Pre(
                    dimId, record, targetPos, record.originPos(), false, baseReturnCost));
            if (pre.isCancelled()) {
                home.stationRegistry.releaseBayReservation(record.originPos(), record.id());
                return false;
            }

            int returnBay = originReturnBay.getAsInt();
            RoutePlanner.RouteRequest returnRouteReq = RoutePlanner.RouteRequest.forDrone(
                    dimId,
                    droneSpec.vehicleId(),
                    record.vehicleKind(),
                    targetPos,
                    record.targetBay(),
                    record.originPos(),
                    returnBay,
                    record.laneSlot(),
                    record.maxObstacleY(),
                    bridge.heightSampler(),
                    true
            );
            RoutePlanner.RoutePlanResult returnPlan = record.isRift()
                    ? RoutePlanner.RoutePlanResult.ok(DroneFlight.riftPath(
                            targetPos, record.targetBay(), record.originPos(), returnBay))
                    : activeRoutePlanners().planRoute(returnRouteReq);
            if (!returnPlan.success()) {
                home.stationRegistry.releaseBayReservation(record.originPos(), record.id());
                return false;
            }

            boolean paid = bridge.tryPayReturnAtTarget(record, pre.returnCost());
            if (!paid) {
                // Target lacks energy: release origin bay reservation immediately so no bay is leaked
                home.stationRegistry.releaseBayReservation(record.originPos(), record.id());
                return false;
            }

            // Target paid and origin bay reserved: release target bay and lift off!
            stationRegistry.releaseBayReservation(targetPos, record.id());
            record.setOriginBay(returnBay);
            record.setWaypoints(returnPlan.waypoints());
            record.setPhase(TransitPhase.EN_ROUTE_RETURN);
            record.setTicksWaiting(0);
            if (record.isRift()) {
                // Cargo has been fully unloaded. Move only the empty return leg, once.
                record.setRiftDeparture(dimId);
                record.setPhysicalEntityLoaded(false);
                activeTransits.remove(record.id());
                home.registerTransit(record);
            }
            returnDeparted.add(record);
            activeEventBus().post(new ReturnDepartEvent.Post(
                    dimId, record, targetPos, record.originPos(), false, pre.returnCost()));
            return true;
        } else {
            // Non-prepaid boat return fallback
            VehicleSpec boatSpec = TransiteraApi.vehicles().fromVehicleKind(VehicleKind.ELECTRIC_CARGO_BOAT);
            FreightCostContext returnCtx = FreightCostContext.builder(boatSpec)
                    .dimensionId(dimId)
                    .endpoints(targetPos, record.originPos())
                    .autoReturn(true)
                    .returnLeg(true)
                    .build();
            EnergyCost returnCost = EnergyCostCalculator.boatCost(false, returnCtx, activeCostPipeline());
            ReturnDepartEvent.Pre pre = activeEventBus().post(new ReturnDepartEvent.Pre(
                    dimId, record, targetPos, record.originPos(), false, returnCost));
            if (pre.isCancelled()) {
                return false;
            }
            if (!bridge.tryPayReturnAtTarget(record, pre.returnCost())) {
                return false;
            }
            startBoatReturnLeg(record);
            returnDeparted.add(record);
            activeEventBus().post(new ReturnDepartEvent.Post(
                    dimId, record, targetPos, record.originPos(), false, pre.returnCost()));
            return true;
        }
    }

    private void startBoatReturnLeg(TransitRecord record) {
        List<Vec3d> reversed = new ArrayList<>(record.waypoints());
        Collections.reverse(reversed);
        record.setWaypoints(reversed);
        record.setPhase(TransitPhase.EN_ROUTE_RETURN);
        record.setTicksWaiting(0);
    }

    private void updateChunkMaterialization(
            TransitRecord record,
            TransitWorldBridge bridge,
            List<TransitRecord> toMaterialize,
            List<TransitRecord> toDematerialize,
            List<TransitRecord> toSync
    ) {
        if (!activeTransits.containsKey(record.id())) {
            return; // Return leg already handed to its landing world.
        }
        Vec3d pos = record.currentPos();
        boolean loaded = record.isRiftAscent() ? bridge.isRiftAscentLoaded(record)
                : bridge.isChunkLoaded(pos.chunkX(), pos.chunkZ());
        if (loaded) {
            if (!record.physicalEntityLoaded()) {
                record.setPhysicalEntityLoaded(true);
                toMaterialize.add(record);
            }
            toSync.add(record);
        } else {
            if (record.physicalEntityLoaded()) {
                if (record.hasRider()) {
                    // Never dematerialize a boat carrying a seated player
                    toSync.add(record);
                } else {
                    record.setPhysicalEntityLoaded(false);
                    toDematerialize.add(record);
                }
            }
        }
    }

    private void enqueuePendingArrival(BlockPos3i targetPos, UUID transitId) {
        List<UUID> queue = pendingArrivals.computeIfAbsent(targetPos, k -> new ArrayList<>());
        if (!queue.contains(transitId)) {
            queue.add(transitId);
        }
    }

    private void removePendingArrival(BlockPos3i targetPos, UUID transitId) {
        List<UUID> queue = pendingArrivals.get(targetPos);
        if (queue != null) {
            queue.remove(transitId);
            if (queue.isEmpty()) {
                pendingArrivals.remove(targetPos);
            }
        }
    }

    private static void updateYawIfHorizontal(TransitRecord record, Vec3d from, Vec3d to) {
        if (to.subtract(from).horizontalLengthSquared() > 1e-6) {
            record.setYaw(Vec3d.horizontalYawDegrees(from, to));
        }
    }

    private static double moveToward(double current, double target, double maxDelta) {
        double diff = target - current;
        if (Math.abs(diff) <= maxDelta) {
            return target;
        }
        return current + Math.copySign(maxDelta, diff);
    }
}
