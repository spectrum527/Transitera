package com.transitera.trera;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.api.event.TransitCancelEvent;
import com.transitera.trera.api.network.FreightQuoteResult;
import com.transitera.trera.api.network.LogisticsNetworkBackend;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.network.StationStatusView;
import com.transitera.trera.api.network.TransitStatusView;
import com.transitera.trera.api.remote.RemoteStationAction;
import com.transitera.trera.api.remote.RemoteStationActionResult;
import com.transitera.trera.api.remote.RemoteStationAdapter;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.api.remote.RemoteStationTarget;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.CommBinding;
import com.transitera.trera.core.CommStationStatus;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.RfChipTier;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests Layer 3 & 4 remote station registry/adapters, open terminal resolution, station radius &
 * metadata queries, cross-dimension {@link com.transitera.trera.api.network.LogisticsNetworkApi},
 * and concurrent thread safety.
 */
class TransiteraRemoteAndNetworkTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";

    @BeforeEach
    void setUp() {
        TransiteraApi.resetToDefaults();
    }

    @AfterEach
    void tearDown() {
        TransiteraApi.resetToDefaults();
    }

    @Test
    void remoteStationRegistryResolvesDirectTargetsAndPriorityAdaptersWithoutSubclassing() {
        record ThirdPartyDepot(String name, double eu) {
        }

        BlockPos3i pos = new BlockPos3i(42, 70, -18);
        ThirdPartyDepot foreignBlockEntity = new ThirdPartyDepot("Create Rail Terminal", 12_500.0);

        // Register adapter translating foreignBlockEntity into RemoteStationTarget
        TransiteraApi.remoteStations().registerAdapter(new RemoteStationAdapter() {
            @Override
            public String adapterId() {
                return "addon:rail_depot_adapter";
            }

            @Override
            public int priority() {
                return 20;
            }

            @Override
            public Optional<RemoteStationTarget> adapt(
                    String dimensionId,
                    BlockPos3i p,
                    String blockId,
                    Object hostObject
            ) {
                if (!(hostObject instanceof ThirdPartyDepot depot)) {
                    return Optional.empty();
                }
                return Optional.of(new RemoteStationTarget() {
                    @Override
                    public RemoteStationSnapshot snapshot() {
                        return new RemoteStationSnapshot(
                                dimensionId, p, "addon:rail_depot", blockId,
                                depot.name(), true, "status.addon.ready",
                                depot.eu(), 50_000.0, Map.of("gauge", "standard")
                        );
                    }

                    @Override
                    public RemoteStationActionResult performAction(RemoteStationAction action) {
                        if (RemoteStationAction.ACTION_DISPATCH.equals(action.actionId())) {
                            return RemoteStationActionResult.ok("status.addon.dispatched", true);
                        }
                        return RemoteStationActionResult.fail("status.addon.unsupported");
                    }
                });
            }
        });

        Optional<RemoteStationTarget> resolved = TransiteraApi.remoteStations()
                .resolve(OVERWORLD, pos, "addon:rail_depot_block", foreignBlockEntity);
        assertTrue(resolved.isPresent());
        RemoteStationSnapshot snap = resolved.get().snapshot();
        assertEquals("Create Rail Terminal", snap.customName());
        assertEquals("addon:rail_depot", snap.stationTypeId());
        assertEquals(12_500.0, snap.storedEu(), 1e-9);
        assertTrue(snap.legacyStationType().isEmpty());

        RemoteStationActionResult dispatchRes = resolved.get().performAction(RemoteStationAction.dispatch("player-1"));
        assertTrue(dispatchRes.success());
        assertTrue(dispatchRes.consumeTerminalEnergy());

        // Direct coordinate registration takes precedence over adapters when hostObject is null
        BlockPos3i directPos = new BlockPos3i(10, 64, 10);
        TransiteraApi.remoteStations().registerDirectTarget(OVERWORLD, directPos, new RemoteStationTarget() {
            @Override
            public RemoteStationSnapshot snapshot() {
                return new RemoteStationSnapshot(
                        OVERWORLD, directPos, "trera:smart_port", "trera:smart_port",
                        "Virtual Harbor", true, "status.trera.ready", 9_000.0, 14_400.0);
            }

            @Override
            public RemoteStationActionResult performAction(RemoteStationAction action) {
                return RemoteStationActionResult.ok("status.trera.ready", false);
            }
        });
        assertTrue(TransiteraApi.remoteStations().resolve(OVERWORLD, directPos, "trera:smart_port", null).isPresent());
    }

    @Test
    void terminalTargetResolverOpenSupportsMixedNativeAndCustomRemoteSnapshots() {
        BlockPos3i playerPos = new BlockPos3i(0, 64, 0);
        BlockPos3i commPos = new BlockPos3i(100, 64, 0);
        CommBinding binding = new CommBinding(OVERWORLD, commPos);

        RemoteStationSnapshot nativePort = new RemoteStationSnapshot(
                OVERWORLD, commPos.east(), "trera:smart_port", "trera:smart_port",
                "Harbor North", true, "status.trera.ready", 8_000.0, 14_400.0);
        RemoteStationSnapshot customDepot = new RemoteStationSnapshot(
                OVERWORLD, commPos.west(), "addon:rail_depot", "addon:rail_depot_block",
                "Alpha Rail Hub", true, "status.addon.ready", 20_000.0, 50_000.0);

        List<TerminalTargetResolver.OpenTerminalTargetEntry> rows = TerminalTargetResolver.resolveOpen(
                OVERWORLD,
                playerPos,
                List.of(binding),
                b -> TerminalTargetResolver.OpenCommProbeResult.present(true, List.of(nativePort, customDepot))
        );

        assertEquals(2, rows.size());
        // Alphabetical: Alpha Rail Hub < Harbor North
        assertEquals("Alpha Rail Hub", rows.get(0).stationName());
        assertEquals(CommStationStatus.ONLINE, rows.get(0).status());
        assertTrue(rows.get(0).isConnectable());
        assertTrue(rows.get(0).matchesFilter("rail_depot"));
        assertTrue(rows.get(0).matchesFilter("rail depot"));
        assertTrue(rows.get(0).toLegacyEntry().isEmpty(), "Custom station type cannot down-cast to legacy enum");

        assertEquals("Harbor North", rows.get(1).stationName());
        assertEquals(StationType.SMART_PORT, rows.get(1).legacyStationType());
        assertTrue(rows.get(1).toLegacyEntry().isPresent());

        // Legacy bridge helper extracts built-in stations cleanly while ignoring third-party types
        var legacyProbe = TerminalTargetResolver.CommProbeResult.fromRemoteSnapshots(true, List.of(nativePort, customDepot));
        assertEquals(1, legacyProbe.adjacentStations().size());
        assertEquals(StationType.SMART_PORT, legacyProbe.adjacentStations().get(0).type());
    }

    @Test
    void stationRegistryRadiusQueryAndCustomMetadataWorkAcrossUnloadedChunks() {
        StationRegistry registry = new StationRegistry(OVERWORLD);
        BlockPos3i center = new BlockPos3i(100, 64, 100);
        BlockPos3i nearPort = new BlockPos3i(110, 62, 100); // horiz dist = 10
        BlockPos3i edgeCargo = new BlockPos3i(130, 120, 140); // horiz dist = sqrt(30^2 + 40^2) = 50 (exact boundary)
        BlockPos3i farCargo = new BlockPos3i(151, 64, 100); // horiz dist = 51 (outside 50)

        registry.register(nearPort, StationType.SMART_PORT, "Near Port", new BlockPos3i(111, 62, 100));
        registry.register(edgeCargo, StationType.CARGO_STATION, "High Altitude Edge", null);
        registry.register(farCargo, StationType.CARGO_STATION, "Far Outpost", null);

        registry.setStationTypeId(edgeCargo, "addon:sky_cargo_station");
        registry.putCustomExtension(edgeCargo, "owner_guild", "ironworks");

        var within50 = registry.findWithinRadius(center, 50);
        assertEquals(2, within50.size());
        assertEquals(nearPort, within50.get(0).pos());
        assertEquals(edgeCargo, within50.get(1).pos());

        assertEquals(Optional.of("addon:sky_cargo_station"), registry.stationTypeIdOf(edgeCargo));
        assertEquals(Map.of("owner_guild", "ironworks"), registry.customExtensionsOf(edgeCargo));
    }

    @Test
    void logisticsNetworkApiSupportsMultiDimensionQueriesEtaQuotesTargetsAndDispatch() {
        StationRegistry owReg = new StationRegistry(OVERWORLD);
        VirtualTransitEngine owEngine = new VirtualTransitEngine(owReg);
        BlockPos3i owA = new BlockPos3i(0, 64, 0);
        BlockPos3i owB = new BlockPos3i(160, 64, 0);
        owReg.register(owA, StationType.CARGO_STATION, "Overworld Origin", null);
        owReg.register(owB, StationType.CARGO_STATION, "Overworld Target", null);

        StationRegistry netherReg = new StationRegistry(NETHER);
        VirtualTransitEngine netherEngine = new VirtualTransitEngine(netherReg);
        BlockPos3i netherPort = new BlockPos3i(10, 32, 10);
        netherReg.register(netherPort, StationType.SMART_PORT, "Lava Pier", new BlockPos3i(11, 32, 10));

        AtomicReference<BlockPos3i> configuredTarget = new AtomicReference<>();
        AtomicReference<Boolean> configuredAutoReturn = new AtomicReference<>(false);

        LogisticsNetworkBackend owBackend = new LogisticsNetworkBackend() {
            @Override
            public String dimensionId() {
                return OVERWORLD;
            }

            @Override
            public StationRegistry stationRegistry() {
                return owReg;
            }

            @Override
            public VirtualTransitEngine transitEngine() {
                return owEngine;
            }

            @Override
            public boolean updateStationTarget(BlockPos3i stationPos, BlockPos3i targetPos, Boolean autoReturn) {
                if (!owA.equals(stationPos)) {
                    return false;
                }
                configuredTarget.set(targetPos);
                if (autoReturn != null) {
                    configuredAutoReturn.set(autoReturn);
                }
                return true;
            }

            @Override
            public NetworkDispatchOutcome dispatch(NetworkDispatchRequest request) {
                BlockPos3i dest = request.targetPos() != null ? request.targetPos() : configuredTarget.get();
                boolean autoRet = request.autoReturn() != null ? request.autoReturn() : configuredAutoReturn.get();
                var res = owEngine.dispatchDrone(new VirtualTransitEngine.DroneDispatchRequest(
                        UUID.randomUUID(), VehicleKind.STANDARD_DRONE, request.originPos(), 0, dest,
                        autoRet, true, RfChipTier.TIER_1, UpgradeSummary.EMPTY,
                        5_000.0, 0, EnergyPriority.EU_FIRST, null), null, request.remoteTriggered());
                if (!res.isSuccess()) {
                    return NetworkDispatchOutcome.fail(res.failure());
                }
                return NetworkDispatchOutcome.ok(
                        TransitStatusView.fromTransitRecord(OVERWORLD, res.transit()), res.payment());
            }
        };

        LogisticsNetworkBackend netherBackend = new LogisticsNetworkBackend() {
            @Override
            public String dimensionId() {
                return NETHER;
            }

            @Override
            public StationRegistry stationRegistry() {
                return netherReg;
            }

            @Override
            public VirtualTransitEngine transitEngine() {
                return netherEngine;
            }
        };

        TransiteraApi.network().registerBackend(owBackend);
        TransiteraApi.network().registerBackend(netherBackend);

        assertEquals(Set.of(OVERWORLD, NETHER), TransiteraApi.network().registeredDimensions());
        assertEquals(3, TransiteraApi.network().listAllStations().size());
        assertEquals(2, TransiteraApi.network().listStations(OVERWORLD).size());
        assertEquals(1, TransiteraApi.network().findStationsWithinRadius(OVERWORLD, owA, 50).size());

        // Freight quote across unloaded chunks
        FreightQuoteResult quote = TransiteraApi.network().quoteFreight(
                OVERWORLD, owA, owB, VehicleSpecRegistry.STANDARD_DRONE_ID, false);
        assertTrue(quote.deliverable());
        assertEquals(160, quote.manhattanDistance());
        assertEquals(new EnergyCost(800.0, 1), quote.energyCost());
        assertTrue(quote.estimatedOneWayTicks() > 0);

        // Update target & dispatch programmatically
        assertTrue(TransiteraApi.network().updateStationTarget(OVERWORLD, owA, owB, true));
        NetworkDispatchOutcome outcome = TransiteraApi.network().dispatch(
                NetworkDispatchRequest.builder(OVERWORLD, owA)
                        .requesterId("cpera:peripheral")
                        .build()
        );
        assertTrue(outcome.success());
        assertNotNull(outcome.transitId());
        int initialEta = outcome.transit().estimatedTicksRemaining();
        assertTrue(initialEta > 100);

        // Advance simulation 20 ticks and verify ETA decreases deterministically
        VirtualTransitEngine.TransitWorldBridge bridge = new VirtualTransitEngine.TransitWorldBridge() {
            @Override
            public boolean isChunkLoaded(int chunkX, int chunkZ) {
                return false; // Completely unloaded chunk transit!
            }

            @Override
            public boolean tryUnloadAtTarget(TransitRecord transit) {
                return true;
            }

            @Override
            public boolean tryPayReturnAtTarget(TransitRecord transit, EnergyCost returnCost) {
                return true;
            }
        };
        for (int t = 0; t < 20; t++) {
            owEngine.tick(bridge);
        }

        TransitStatusView liveView = TransiteraApi.network().getTransit(outcome.transitId()).orElseThrow();
        assertTrue(liveView.estimatedTicksRemaining() < initialEta,
                "Expected ETA to decrease after 20 ticks: before=" + initialEta + ", after=" + liveView.estimatedTicksRemaining());
        assertEquals(1, TransiteraApi.network().listAllActiveTransits().size());

        // Programmatic cancellation across dimensions
        assertTrue(TransiteraApi.network().cancelTransit(outcome.transitId(), TransitCancelEvent.CancelReason.API));
        assertTrue(TransiteraApi.network().listAllActiveTransits().isEmpty());
    }

    @Test
    void registriesEventBusAndNetworkApiAreThreadSafeUnderConcurrentAccess() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            StationRegistry reg = new StationRegistry(OVERWORLD);
            VirtualTransitEngine eng = new VirtualTransitEngine(reg);
            TransiteraApi.network().registerBackend(new LogisticsNetworkBackend() {
                @Override
                public String dimensionId() {
                    return OVERWORLD;
                }

                @Override
                public StationRegistry stationRegistry() {
                    return reg;
                }

                @Override
                public VirtualTransitEngine transitEngine() {
                    return eng;
                }
            });

            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < 6; t++) {
                final int worker = t;
                tasks.add(() -> {
                    for (int i = 0; i < 40; i++) {
                        String id = "addon:concurrent_v_" + worker + "_" + i;
                        TransiteraApi.vehicles().register(
                                VehicleSpec.builder(id, id, "trera:cargo_station").build());
                        TransiteraApi.vehicles().get(id);

                        var sub = TransiteraApi.events().subscribe(
                                TransitCancelEvent.class, worker, e -> {
                                });
                        sub.unsubscribe();

                        BlockPos3i pos = new BlockPos3i(worker * 100 + i, 64, i);
                        reg.register(pos, StationType.CARGO_STATION, "S-" + worker + "-" + i, null);
                        List<StationStatusView> views = TransiteraApi.network().listStations(OVERWORLD);
                        assertFalse(views.isEmpty());
                    }
                    return null;
                });
            }

            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get();
            }
            assertEquals(240, reg.size());
            assertTrue(TransiteraApi.vehicles().all().size() >= 243);
        } finally {
            pool.shutdownNow();
        }
    }
}
