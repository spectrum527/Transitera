package com.transitera.trera;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.api.event.CargoUnloadEvent;
import com.transitera.trera.api.event.DispatchEvent;
import com.transitera.trera.api.event.LogisticsEventBus;
import com.transitera.trera.api.event.ReturnDepartEvent;
import com.transitera.trera.api.event.TransitArrivalEvent;
import com.transitera.trera.api.event.TransitCancelEvent;
import com.transitera.trera.api.event.TransitCompleteEvent;
import com.transitera.trera.api.routing.AirspaceNoFlyZone;
import com.transitera.trera.api.routing.FreightCostContext;
import com.transitera.trera.api.routing.FreightCostModifier;
import com.transitera.trera.api.routing.NavigableFluidPolicy;
import com.transitera.trera.api.routing.RoutePlanner;
import com.transitera.trera.api.routing.TrafficPolicy;
import com.transitera.trera.core.AirspaceRoute;
import com.transitera.trera.core.AirspaceRouter;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.EnergyCostCalculator;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.RfChipTier;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TrafficController;
import com.transitera.trera.core.TransitPhase;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import com.transitera.trera.core.WaterGrid;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests Layer 2 two-phase lifecycle events, freight cost pipeline, navigable fluids, custom route
 * planners & airspace no-fly zones, and traffic policy overrides.
 */
class TransiteraEventAndRoutingTest {

    private static final String OVERWORLD = "minecraft:overworld";

    @BeforeEach
    void setUp() {
        TransiteraApi.resetToDefaults();
    }

    @AfterEach
    void tearDown() {
        TransiteraApi.resetToDefaults();
    }

    @Test
    void eventBusOrdersByPriorityIsolatesErrorsAndSupportsUnsubscribe() {
        LogisticsEventBus bus = new LogisticsEventBus();
        List<String> order = new ArrayList<>();
        List<String> caught = new ArrayList<>();
        bus.setErrorHandler((ev, err) -> caught.add(err.getMessage()));

        bus.subscribe(TransitArrivalEvent.class, 20, e -> order.add("p20"));
        var subFaulty = bus.subscribe(TransitArrivalEvent.class, 5, e -> {
            order.add("p5_throws");
            throw new RuntimeException("boom");
        });
        bus.subscribe(TransitArrivalEvent.class, -10, e -> order.add("p-10"));
        bus.subscribe(TransitArrivalEvent.class, 20, e -> order.add("p20_second"));

        TransitRecord dummy = new TransitRecord(
                UUID.randomUUID(), VehicleKind.STANDARD_DRONE,
                BlockPos3i.ZERO, new BlockPos3i(20, 64, 0), 0, 0,
                false, false, List.of(Vec3d.ZERO, new Vec3d(20, 64, 0)), 0.80, false, 0, 64);

        bus.post(new TransitArrivalEvent(OVERWORLD, dummy, new BlockPos3i(20, 64, 0)));
        assertEquals(List.of("p-10", "p5_throws", "p20", "p20_second"), order);
        assertEquals(List.of("boom"), caught);

        order.clear();
        subFaulty.unsubscribe();
        bus.post(new TransitArrivalEvent(OVERWORLD, dummy, new BlockPos3i(20, 64, 0)));
        assertEquals(List.of("p-10", "p20", "p20_second"), order);
    }

    @Test
    void dispatchPreCanVetoOrOverrideCostAndSpeedAndFullLifecycleEventsFireInOrder() {
        StationRegistry registry = new StationRegistry(OVERWORLD);
        BlockPos3i origin = new BlockPos3i(0, 64, 0);
        BlockPos3i target = new BlockPos3i(32, 64, 0);
        registry.register(origin, StationType.CARGO_STATION, "Alpha", null);
        registry.register(target, StationType.CARGO_STATION, "Beta", null);

        VirtualTransitEngine engine = new VirtualTransitEngine(registry);

        // 1. Veto dispatch via DispatchEvent.Pre
        var vetoSub = TransiteraApi.events().subscribe(DispatchEvent.Pre.class, pre -> {
            assertTrue(pre.remoteTriggered());
            pre.cancel("status.addon.storm_grounded");
        });
        var vetoed = engine.dispatchDrone(new VirtualTransitEngine.DroneDispatchRequest(
                UUID.randomUUID(), VehicleKind.STANDARD_DRONE, origin, 0, target,
                true, true, RfChipTier.TIER_1, UpgradeSummary.EMPTY,
                20000.0, 0, EnergyPriority.FE_FIRST, null), null, true);

        assertFalse(vetoed.isSuccess());
        assertEquals(DispatchFailure.EVENT_CANCELLED, vetoed.failure());
        assertEquals("status.addon.storm_grounded", engine.lastCancellationReason());
        assertEquals(6, registry.freeBays(target), "Vetoed dispatch must never reserve a target bay");
        assertTrue(engine.activeTransits().isEmpty());
        vetoSub.unsubscribe();

        // 2. Override cost & speed in DispatchEvent.Pre, capture full lifecycle sequence
        List<String> lifecycle = new ArrayList<>();
        AtomicBoolean holdReturn = new AtomicBoolean(true);
        AtomicReference<CargoUnloadEvent> capturedUnload = new AtomicReference<>();

        TransiteraApi.events().subscribe(DispatchEvent.Pre.class, pre -> {
            lifecycle.add("dispatch.pre");
            pre.setCost(new EnergyCost(250.0, 1));
            pre.setSpeed(1.60);
        });
        TransiteraApi.events().subscribe(DispatchEvent.Post.class, post -> {
            lifecycle.add("dispatch.post");
            assertEquals(250.0, post.payment().feToSpend(), 1e-9);
            assertEquals(1.60, post.transit().baseSpeed(), 1e-9);
        });
        TransiteraApi.events().subscribe(TransitArrivalEvent.class, e -> lifecycle.add("arrival"));
        TransiteraApi.events().subscribe(CargoUnloadEvent.class, e -> {
            lifecycle.add("unload");
            capturedUnload.set(e);
        });
        TransiteraApi.events().subscribe(ReturnDepartEvent.Pre.class, pre -> {
            if (holdReturn.get()) {
                lifecycle.add("return.pre.veto");
                pre.cancel("status.addon.wait_clear_sky");
            } else {
                lifecycle.add("return.pre.allow");
                pre.setReturnCost(new EnergyCost(400.0, 1));
            }
        });
        TransiteraApi.events().subscribe(ReturnDepartEvent.Post.class, post -> {
            lifecycle.add("return.post");
            assertEquals(400.0, post.paidReturnCost().feCost(), 1e-9);
        });
        TransiteraApi.events().subscribe(TransitCompleteEvent.class, e -> lifecycle.add("complete"));

        var ok = engine.dispatchDrone(new VirtualTransitEngine.DroneDispatchRequest(
                UUID.randomUUID(), VehicleKind.STANDARD_DRONE, origin, 0, target,
                true, true, RfChipTier.TIER_1, UpgradeSummary.EMPTY,
                1200.0, 0, EnergyPriority.FE_FIRST, null));
        assertTrue(ok.isSuccess());
        assertEquals(250.0, ok.payment().feToSpend(), 1e-9);
        assertEquals(1.60, ok.transit().baseSpeed(), 1e-9);

        AtomicReference<EnergyCost> paidReturn = new AtomicReference<>();
        VirtualTransitEngine.TransitWorldBridge bridge = new VirtualTransitEngine.TransitWorldBridge() {
            @Override
            public boolean isChunkLoaded(int chunkX, int chunkZ) {
                return true;
            }

            @Override
            public boolean tryUnloadAtTarget(TransitRecord transit) {
                return true;
            }

            @Override
            public VirtualTransitEngine.UnloadReport tryUnloadDetailedAtTarget(TransitRecord transit) {
                return new VirtualTransitEngine.UnloadReport(true, 128, 0);
            }

            @Override
            public boolean tryPayReturnAtTarget(TransitRecord transit, EnergyCost returnCost) {
                paidReturn.set(returnCost);
                return true;
            }
        };

        // Tick until waiting return energy (vetoed on first attempt -> bay must NOT leak!)
        for (int t = 0; t < 100 && ok.transit().phase() != TransitPhase.WAITING_RETURN_ENERGY; t++) {
            engine.tick(bridge);
        }
        assertEquals(TransitPhase.WAITING_RETURN_ENERGY, ok.transit().phase());
        assertEquals(6, registry.freeBays(origin), "Cancelled ReturnDepartEvent.Pre must release origin bay");
        assertNotNull(capturedUnload.get());
        assertEquals(128, capturedUnload.get().acceptedItemCount());
        assertEquals(0, capturedUnload.get().remainingItemCount());

        // Lift return hold and tick to completion
        holdReturn.set(false);
        for (int t = 0; t < 100 && !engine.activeTransits().isEmpty(); t++) {
            engine.tick(bridge);
        }
        assertTrue(engine.activeTransits().isEmpty());
        assertEquals(new EnergyCost(400.0, 1), paidReturn.get());
        assertEquals(
                List.of("dispatch.pre", "dispatch.post", "arrival", "unload",
                        "return.pre.veto", "return.pre.allow", "return.post", "complete"),
                lifecycle
        );
    }

    @Test
    void cancelTransitFiresStructuredCancelReasonEvents() {
        StationRegistry registry = new StationRegistry(OVERWORLD);
        BlockPos3i origin = new BlockPos3i(0, 64, 0);
        BlockPos3i target = new BlockPos3i(24, 64, 0);
        registry.register(origin, StationType.CARGO_STATION, "O", null);
        registry.register(target, StationType.CARGO_STATION, "T", null);

        VirtualTransitEngine engine = new VirtualTransitEngine(registry);
        List<TransitCancelEvent> cancelled = new ArrayList<>();
        TransiteraApi.events().subscribe(TransitCancelEvent.class, cancelled::add);

        var d1 = engine.dispatchDrone(new VirtualTransitEngine.DroneDispatchRequest(
                UUID.randomUUID(), VehicleKind.STANDARD_DRONE, origin, 0, target,
                false, true, RfChipTier.TIER_1, UpgradeSummary.EMPTY, 4000.0, 0, EnergyPriority.FE_FIRST, null));
        assertTrue(engine.cancelTransit(d1.transit().id(), TransitCancelEvent.CancelReason.COMMAND, "operator abort"));
        assertEquals(1, cancelled.size());
        assertEquals(TransitCancelEvent.CancelReason.COMMAND, cancelled.get(0).reason());
        assertEquals("operator abort", cancelled.get(0).detail());
        assertEquals(6, registry.freeBays(target));
    }

    @Test
    void freightCostPipelineChainsPriorityModifiersWithConfigAndAddonStages() {
        TransiteraApi.applyConfig(LogisticsConfig.builder().energyCostMultiplier(1.5).build());
        TransiteraApi.costPipeline().register(new FreightCostModifier() {
            @Override
            public String modifierId() {
                return "addon:flat_rebate";
            }

            @Override
            public int priority() {
                return 300; // Runs after RF chip (100) and config (200)
            }

            @Override
            public EnergyCost modify(FreightCostContext context, EnergyCost currentCost) {
                return new EnergyCost(Math.max(0.0, currentCost.feCost() - 500.0), currentCost.batteryCost());
            }
        });

        // Base boat one-way 12000 FE / 2 bats -> config *1.5 = 18000 FE / 3 bats -> rebate -500 = 17500 FE / 3 bats
        EnergyCost cost = EnergyCostCalculator.boatCost(false);
        assertEquals(17_500.0, cost.feCost(), 1e-9);
        assertEquals(3, cost.batteryCost());
    }

    @Test
    void navigableFluidRegistrySupportsCustomFluidsTagsVehiclePoliciesAndConfigToggle() {
        assertTrue(TransiteraApi.navigableFluids().isNavigable("minecraft:water"));
        assertFalse(TransiteraApi.navigableFluids().isNavigable("minecraft:lava"));

        TransiteraApi.navigableFluids().registerFluid("addon:liquid_oil");
        TransiteraApi.navigableFluids().registerDatapackFluid("#addon:canal_fluids");
        TransiteraApi.navigableFluids().registerPolicy(new NavigableFluidPolicy() {
            @Override
            public String policyId() {
                return "addon:lava_barge_policy";
            }

            @Override
            public boolean isNavigable(String fluidId, String vehicleId, String dimensionId) {
                return "minecraft:lava".equals(fluidId) && "addon:lava_barge".equals(vehicleId);
            }
        });

        assertTrue(TransiteraApi.navigableFluids().isNavigable("addon:liquid_oil"));
        assertTrue(TransiteraApi.navigableFluids().isNavigable(
                "addon:brine", "trera:electric_cargo_boat", OVERWORLD,
                (fluid, tag) -> fluid.equals("addon:brine") && tag.equals("addon:canal_fluids")));
        assertTrue(TransiteraApi.navigableFluids().isNavigable("minecraft:lava", "addon:lava_barge"));
        assertFalse(TransiteraApi.navigableFluids().isNavigable("minecraft:lava", "trera:electric_cargo_boat"));

        // Config allowCustomFluidWaterways = false restricts strictly to built-in water
        TransiteraApi.applyConfig(LogisticsConfig.builder().allowCustomFluidWaterways(false).build());
        assertTrue(TransiteraApi.navigableFluids().isNavigable("minecraft:water"));
        assertFalse(TransiteraApi.navigableFluids().isNavigable("addon:liquid_oil"));
        assertFalse(TransiteraApi.navigableFluids().isNavigable("minecraft:lava", "addon:lava_barge"));
    }

    @Test
    void routePlannerRegistrySupportsPriorityFallbackAndAirspaceNoFlyZones() {
        BlockPos3i origin = new BlockPos3i(0, 64, 0);
        BlockPos3i target = new BlockPos3i(100, 64, 0);

        // Register a tall no-fly zone directly across the flight path at x in [40..60], z in [-10..10], maxY = 180
        AirspaceNoFlyZone reactorDome = new AirspaceNoFlyZone(
                "addon:reactor_dome", OVERWORLD, 40, 60, -10, 60, 180, 10, 6);
        TransiteraApi.routes().registerNoFlyZone(reactorDome);

        // Route intersecting no-fly zone elevates cruiseY above 180 + 6 + 16 = 202
        AirspaceRoute direct = AirspaceRouter.planRoute(
                OVERWORLD, origin, 0, target, 1, 64, 0, Integer.MAX_VALUE,
                TransiteraApi.routes().noFlyZonesFor(OVERWORLD));
        assertTrue(direct.cruiseY() >= 202.0, "Expected cruiseY >= 202 over no-fly dome, got " + direct.cruiseY());

        // Non-intersecting route far north at z = 50 stays at baseline cruiseY = 64 + 16 = 80
        AirspaceRoute northCorridor = AirspaceRouter.planRoute(
                OVERWORLD, new BlockPos3i(0, 64, 50), 0, new BlockPos3i(100, 64, 50), 1, 64, 0,
                Integer.MAX_VALUE, TransiteraApi.routes().noFlyZonesFor(OVERWORLD));
        assertEquals(80.0, northCorridor.cruiseY(), 1e-9);

        // High-priority planner passes -> lower-priority custom planner handles custom corridor
        AtomicInteger passPlannerCalls = new AtomicInteger();
        TransiteraApi.routes().register(new RoutePlanner() {
            @Override
            public String plannerId() {
                return "addon:pass_through";
            }

            @Override
            public int priority() {
                return 10;
            }

            @Override
            public boolean supports(RouteRequest request) {
                return true;
            }

            @Override
            public RoutePlanResult plan(RouteRequest request) {
                passPlannerCalls.incrementAndGet();
                return RoutePlanResult.pass();
            }
        });

        List<Vec3d> customWaypoints = List.of(new Vec3d(0.5, 65.05, 0.5), new Vec3d(50.5, 140.0, 30.5), new Vec3d(100.5, 65.05, 0.5));
        TransiteraApi.routes().register(new RoutePlanner() {
            @Override
            public String plannerId() {
                return "addon:scenic_detour";
            }

            @Override
            public int priority() {
                return 20;
            }

            @Override
            public boolean supports(RouteRequest request) {
                return "addon:scenic_drone".equals(request.vehicleId());
            }

            @Override
            public RoutePlanResult plan(RouteRequest request) {
                return RoutePlanResult.ok(customWaypoints, 140);
            }
        });

        // Custom vehicle gets scenic_detour waypoints
        var scenicResult = TransiteraApi.routes().planRoute(RoutePlanner.RouteRequest.forDrone(
                OVERWORLD, "addon:scenic_drone", VehicleKind.STANDARD_DRONE,
                origin, 0, target, 1, 0, 64, null, false));
        assertTrue(scenicResult.success());
        assertEquals(customWaypoints, scenicResult.waypoints());
        assertEquals(1, passPlannerCalls.get());

        // Built-in drone falls back cleanly to AirspaceRouter honoring reactor_dome no-fly zone!
        var builtInResult = TransiteraApi.routes().planRoute(RoutePlanner.RouteRequest.forDrone(
                OVERWORLD, "trera:standard_drone", VehicleKind.STANDARD_DRONE,
                origin, 0, target, 1, 0, 64, null, false));
        assertTrue(builtInResult.success());
        assertTrue(builtInResult.waypoints().get(1).y() >= 202.0);
    }

    @Test
    void trafficPolicyRegistryOverridesRightOfWayPriorityAndSpeedLimit() {
        UUID lowId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID highId = UUID.fromString("00000000-0000-0000-0000-000000000099");

        // Two opposing boats approaching in a 1-block narrow canal (normally lowId yields to highId)
        TransitRecord lowBoat = new TransitRecord(
                lowId, VehicleKind.ELECTRIC_CARGO_BOAT,
                new BlockPos3i(0, 62, 0), new BlockPos3i(20, 62, 0), -1, -1, false, false,
                List.of(new Vec3d(9.0, 62.9, 0.5), new Vec3d(20.5, 62.9, 0.5)), 0.35, false, 0, 0);
        TransitRecord highBoat = new TransitRecord(
                highId, VehicleKind.ELECTRIC_CARGO_BOAT,
                new BlockPos3i(20, 62, 0), new BlockPos3i(0, 62, 0), -1, -1, false, false,
                List.of(new Vec3d(11.0, 62.9, 0.5), new Vec3d(0.5, 62.9, 0.5)), 0.35, false, 0, 0);

        WaterGrid narrowCanal = new WaterGrid() {
            @Override
            public boolean isNavigableWater(int x, int y, int z) {
                return y == 62 && z == 0 && x >= 0 && x <= 20;
            }

            @Override
            public boolean isPassableHeadroom(int x, int y, int z) {
                return y == 63;
            }
        };

        TrafficController controller = new TrafficController();
        List<TransitRecord> fleet = List.of(lowBoat, highBoat);

        // Baseline: lowBoat yields, highBoat proceeds at full speed
        assertTrue(controller.evaluate(lowBoat, fleet, narrowCanal).yielding());
        assertFalse(controller.evaluate(highBoat, fleet, narrowCanal).yielding());

        // Policy grants priority right-of-way to lowId (e.g. express vessel) and enforces 0.6x harbor speed cap
        TransiteraApi.traffic().register(new TrafficPolicy() {
            @Override
            public String policyId() {
                return "addon:express_right_of_way";
            }

            @Override
            public OptionalInt comparePriority(TransitRecord self, TransitRecord other) {
                if (self.id().equals(lowId) && other.id().equals(highId)) {
                    return OptionalInt.of(1); // higher priority!
                }
                if (self.id().equals(highId) && other.id().equals(lowId)) {
                    return OptionalInt.of(-1); // lower priority!
                }
                return OptionalInt.empty();
            }

            @Override
            public TrafficController.TrafficDecision adjust(
                    TransitRecord self,
                    Collection<TransitRecord> allTransits,
                    WaterGrid waterGrid,
                    TrafficController.TrafficDecision baseline
            ) {
                return new TrafficController.TrafficDecision(
                        Math.min(baseline.speedFactor(), 0.60),
                        baseline.targetStarboardOffset(),
                        baseline.targetVerticalOffset(),
                        baseline.yielding(),
                        baseline.deadlockEscaping()
                );
            }
        });

        TrafficController.TrafficDecision lowDecision = controller.evaluate(lowBoat, fleet, narrowCanal);
        TrafficController.TrafficDecision highDecision = controller.evaluate(highBoat, fleet, narrowCanal);

        assertFalse(lowDecision.yielding(), "Express boat should now hold right-of-way");
        assertEquals(0.60, lowDecision.speedFactor(), 1e-9);
        assertTrue(highDecision.yielding(), "Regular boat should yield to express boat");
        assertEquals(0.0, highDecision.speedFactor(), 1e-9);
    }
}
