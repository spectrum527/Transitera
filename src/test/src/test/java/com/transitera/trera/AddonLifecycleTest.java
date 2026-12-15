package com.transitera.trera;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.TransiteraExtensionContext;
import com.transitera.trera.api.TransiteraExtensionProvider;
import com.transitera.trera.api.TransiteraExtensions;
import com.transitera.trera.api.catalog.DatapackCatalog;
import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.event.DispatchEvent;
import com.transitera.trera.api.remote.RemoteStationAction;
import com.transitera.trera.api.remote.RemoteStationActionResult;
import com.transitera.trera.api.remote.RemoteStationAdapter;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.api.remote.RemoteStationTarget;
import com.transitera.trera.core.CommBinding;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.RfChipTier;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AddonLifecycleTest {
    private static final String ID = "addon:hauler";
    private static final VehicleSpec DRONE = VehicleSpec.builder(ID, "addon:hauler_item", "trera:cargo_station")
            .cargoSlots(24).airborne(true).baseSpeed(1.37).energyMultiplier(3.0)
            .metadata(Map.of("renderer", "custom")).build();

    @BeforeEach
    @AfterEach
    void reset() {
        TransiteraApi.resetToDefaults();
    }

    @Test
    void addonDroneKeepsSpecAndItemAcrossSaveAndMissingAddon() {
        TransiteraApi.vehicles().register(DRONE);
        for (var model : new VehicleKind[]{VehicleKind.STANDARD_DRONE, VehicleKind.HEAVY_DRONE}) {
            var registry = new StationRegistry("minecraft:overworld");
            var origin = new BlockPos3i(0, 64, 0);
            var target = new BlockPos3i(128, 64, 0);
            registry.register(origin, StationType.CARGO_STATION, "a", null);
            registry.register(target, StationType.CARGO_STATION, "b", null);
            var engine = new VirtualTransitEngine(registry);
            String tag = "{id:'addon:hauler_item',tag:{serial:73}}";
            var result = engine.dispatchDrone(new VirtualTransitEngine.DroneDispatchRequest(
                    UUID.randomUUID(), model, origin, 0, target, true, true, RfChipTier.TIER_1,
                    UpgradeSummary.EMPTY, 57600, 0, EnergyPriority.FE_FIRST, null, ID, tag));
            assertTrue(result.isSuccess(), () -> String.valueOf(result.failure()));
            assertEquals(9600, result.payment().feToSpend());
            engine.loadSnapshots(engine.captureSnapshots());
            var restored = engine.getTransit(result.transit().id()).orElseThrow();
            assertEquals(1.37, restored.baseSpeed());
            assertEquals(ID, restored.vehicleId());
            assertEquals(tag, restored.vehicleTag());
            var frozen = restored.toSnapshot();
            var bridge = new VirtualTransitEngine.TransitWorldBridge() {
                @Override public boolean isChunkLoaded(int x, int z) { return true; }
                @Override public boolean tryUnloadAtTarget(TransitRecord flight) { return true; }
                @Override public boolean tryPayReturnAtTarget(TransitRecord flight,
                        com.transitera.trera.core.EnergyCost price) {
                    assertEquals(9600, price.feCost());
                    return true;
                }
            };
            TransiteraApi.vehicles().unregister(ID);
            for (int i = 0; i < 200; i++) engine.tick(bridge);
            assertEquals(frozen, restored.toSnapshot());
            TransiteraApi.vehicles().register(DRONE);
            for (int i = 0; i < 500 && restored.phase() != com.transitera.trera.core.TransitPhase.EN_ROUTE_RETURN; i++) engine.tick(bridge);
            assertEquals(com.transitera.trera.core.TransitPhase.EN_ROUTE_RETURN, restored.phase());
            assertEquals(tag, restored.vehicleTag());
            assertEquals(ID, restored.vehicleId());
        }
    }

    @Test
    void resourcesHonorDependenciesAndRemainRemovableAcrossRepeatedReloads() {
        TransiteraApi.vehicles().register(DRONE);
        for (int i = 0; i < 2; i++) {
            TransiteraApi.beginDatapackReload();
            assertSame(DRONE, TransiteraApi.vehicles().get(ID).orElseThrow());
            assertTrue(TransiteraApi.rfChips().get("addon:hidden").isEmpty());
            assertTrue(TransiteraApi.rfChips().get("addon:spi").isEmpty());
            assertTrue(TransiteraApi.rfChips().get("addon:temporary").isEmpty());
            DatapackCatalog.apply("vehicles", "test", """
                    {"requiredModId":"absent","entries":[{"id":"addon:hauler","cargoSlots":5}]}
                    """, "present"::equals, message -> fail(message));
            DatapackCatalog.apply("vehicles", "test", """
                    {"required_mod_id":"present","vehicles":[{"id":"addon:hauler","base_speed":2.0}]}
                    """, "present"::equals, message -> fail(message));
            var changed = TransiteraApi.vehicles().get(ID).orElseThrow();
            assertEquals(2.0, changed.baseSpeed());
            assertEquals(24, changed.cargoSlots());
            assertEquals(DRONE.metadata(), changed.metadata());
            assertEquals(DRONE.itemId(), changed.itemId());
            assertEquals(3.0, changed.energyMultiplier());
            DatapackCatalog.apply("rf_chips", "test", """
                    {"layer":"built_in","rfChips":[{"id":"addon:hidden","requiredModId":"missing"},
                      {"id":"addon:temporary"},{"id":"addon:spi","layer":"spi_api"}]}
                    """, "present"::equals, message -> fail(message));
            assertTrue(TransiteraApi.rfChips().get("addon:hidden").isEmpty());
            assertEquals(RegistrationLayer.DATAPACK, TransiteraApi.rfChips().layerOf("addon:temporary").orElseThrow());
            assertEquals(RegistrationLayer.DATAPACK, TransiteraApi.rfChips().layerOf("addon:spi").orElseThrow());
        }
    }

    @Test
    void shorthandArraysAndExplicitFuelKeysRemainCompatible() {
        DatapackCatalog.apply("navigable_fluids", "test", """
                {"entries":["addon:oil", "addon:diesel",
                            {"id":"addon:diesel","remove":true,"disabled":false}]}
                """, mod -> true, message -> fail(message));
        var fluids = TransiteraApi.navigableFluids().registeredFluids();
        assertTrue(fluids.contains("addon:oil"));
        assertFalse(fluids.contains("addon:diesel"));
        DatapackCatalog.apply("battery_fuels", "test", """
                {"id":"addon:power","itemOrTagId":"#addon:cells","batteryEquivalent":3}
                """, mod -> true, message -> fail(message));
        var fuel = TransiteraApi.batteryFuels().get("addon:power").orElseThrow();
        assertTrue(fuel.isTag());
        assertEquals("#addon:cells", fuel.itemOrTagId());
        TransiteraApi.beginDatapackReload();
        assertTrue(TransiteraApi.batteryFuels().get("addon:power").isEmpty());
        assertFalse(TransiteraApi.navigableFluids().registeredFluids().contains("addon:oil"));
    }

    @Test
    void builtInTemplateDoesNotMaskJavaRegistrationsAndChipRangeCanBeOverridden() {
        String template = """
                {"layer":"built_in","entries":[{"vehicleId":"trera:standard_drone","baseSpeed":0.8}]}
                """;
        DatapackCatalog.apply("vehicles", "test", template, mod -> true, message -> fail(message));
        assertEquals(RegistrationLayer.BUILT_IN, TransiteraApi.vehicles().layerOf("trera:standard_drone").orElseThrow());
        var spiDrone = TransiteraApi.vehicles().get("trera:standard_drone").orElseThrow()
                .toBuilder().baseSpeed(1.99).build();
        TransiteraApi.vehicles().register(spiDrone);
        DatapackCatalog.apply("vehicles", "test", template, mod -> true, message -> fail(message));
        assertSame(spiDrone, TransiteraApi.vehicles().get("trera:standard_drone").orElseThrow());
        TransiteraApi.rfChips().register(RfChipSpec.builder(ID, ID).maxRange(RfChipSpec.UNLIMITED_RANGE).build());
        DatapackCatalog.apply("rf_chips", "test", """
                {"id":"addon:hauler","maxRange":130}
                """, mod -> true, message -> fail(message));
        assertEquals(130, TransiteraApi.rfChips().get(ID).orElseThrow().maxRange());
    }

    @Test
    void adapterUsesServerIdentityPermissionSupportedActionsAndPosition() {
        var registry = TransiteraApi.remoteStations();
        String dimension = "minecraft:overworld";
        var comm = new BlockPos3i(3, 45, 9);
        var pos = new BlockPos3i(4, 45, 9);
        var actor = UUID.randomUUID().toString();
        var calls = new ArrayList<String>();
        var target = new RemoteStationTarget() {
            boolean allowed = true;

            @Override public RemoteStationSnapshot snapshot() {
                return new RemoteStationSnapshot(dimension, pos, "addon:depot", "addon:terminal", "",
                        true, "", 0, 0);
            }

            @Override public boolean allowsTerminalAccess(String id) { return allowed && actor.equals(id); }

            @Override public boolean supportsAction(String id) {
                return RemoteStationAction.ACTION_OPEN_UI.equals(id) || RemoteStationAction.ACTION_DISPATCH.equals(id);
            }

            @Override public RemoteStationActionResult performAction(RemoteStationAction action) {
                calls.add(action.actionId());
                return RemoteStationActionResult.ok("", false);
            }
        };
        registry.registerAdapter(new RemoteStationAdapter() {
            @Override public String adapterId() { return "addon:depot"; }
            @Override public java.util.Optional<RemoteStationTarget> adapt(
                    String dimensionId, BlockPos3i block, String blockId, Object host) {
                return java.util.Optional.of(target);
            }
        });
        assertTrue(registry.terminalTarget(dimension, comm, "addon:terminal", null, actor).isEmpty());
        assertTrue(registry.terminalTarget(dimension, pos, "addon:terminal", null, "other").isEmpty());
        var live = registry.terminalTarget(dimension, pos, "addon:terminal", null, actor).orElseThrow();
        var rows = TerminalTargetResolver.resolveOpen(dimension, BlockPos3i.ZERO,
                java.util.List.of(new CommBinding(dimension, comm)),
                binding -> TerminalTargetResolver.OpenCommProbeResult.present(true, java.util.List.of(live.snapshot())));
        var row = rows.get(0).toTerminalEntry();
        assertTrue(row.external() && row.isConnectable());
        assertEquals("addon:depot", row.displayTitle());
        assertTrue(live.perform(new RemoteStationAction(RemoteStationAction.ACTION_OPEN_UI, actor, Map.of())).success());
        assertFalse(live.perform(new RemoteStationAction(RemoteStationAction.ACTION_SET_TARGET, actor, Map.of())).success());
        target.allowed = false;
        assertFalse(live.perform(RemoteStationAction.dispatch(actor)).success());
        assertTrue(registry.terminalTarget(dimension, pos, "addon:terminal", null, actor).isEmpty());
        assertEquals(java.util.List.of(RemoteStationAction.ACTION_OPEN_UI), calls);
    }

    @Test
    void repeatedReloadCleansBrokenProvidersAndPreservesIndependentRegistrations() {
        TransiteraExtensions.registerProvider(new Provider("addon:broken", 4, true));
        TransiteraExtensions.registerProvider(new Provider("addon:healthy", 5, false));
        for (int i = 0; i < 2; i++) {
            var errors = new ArrayList<String>();
            TransiteraExtensions.reloadAll((id, error) -> errors.add(id));
            assertEquals(java.util.List.of("addon:broken"), errors);
            assertEquals(5, TransiteraApi.rfChips().get(ID).orElseThrow().maxRange());
            // Two provider listeners plus one listener from the SPI discovery fixture.
            assertEquals(3, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
        }
        var independent = RfChipSpec.builder(ID, ID).maxRange(111).build();
        TransiteraApi.rfChips().register(independent);
        assertTrue(TransiteraExtensions.unregisterProvider("addon:healthy"));
        assertSame(independent, TransiteraApi.rfChips().get(ID).orElseThrow());
        assertEquals(1, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
    }

    private record Provider(String providerId, int range, boolean broken) implements TransiteraExtensionProvider {
        @Override public void register(TransiteraExtensionContext context) {
            context.rfChips().register(RfChipSpec.builder(ID, ID).maxRange(range).build());
            context.navigableFluids().registerFluid("addon:oil");
            context.subscribe(DispatchEvent.Pre.class, event -> {});
            context.events().subscribe(DispatchEvent.Pre.class, event -> {});
            if (broken) throw new IllegalStateException("broken fixture");
        }
    }

    @Test
    void failedRegistrationAndUnloadingRestoreShadowedValuesAndSubscriptions() {
        var original = RfChipSpec.builder(ID, ID).maxRange(641).build();
        TransiteraApi.rfChips().register(original);
        var errors = new ArrayList<String>();
        assertFalse(TransiteraExtensions.registerProvider(new Provider("addon:broken", 1, true),
                (id, error) -> errors.add(id)));
        assertEquals(java.util.List.of("addon:broken"), errors);
        assertSame(original, TransiteraApi.rfChips().get(ID).orElseThrow());
        assertEquals(0, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
        assertFalse(TransiteraApi.navigableFluids().registeredFluids().contains("addon:oil"));
        assertTrue(TransiteraExtensions.unregisterProvider("addon:broken"));
        assertTrue(TransiteraExtensions.registerProvider(new Provider("addon:a", 4, false)));
        assertTrue(TransiteraExtensions.registerProvider(new Provider("addon:b", 8, false)));
        assertEquals(4, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
        assertTrue(TransiteraExtensions.unregisterProvider("addon:a"));
        assertEquals(8, TransiteraApi.rfChips().get(ID).orElseThrow().maxRange());
        assertEquals(2, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
        assertTrue(TransiteraExtensions.unregisterProvider("addon:b"));
        assertSame(original, TransiteraApi.rfChips().get(ID).orElseThrow());
        assertFalse(TransiteraApi.navigableFluids().registeredFluids().contains("addon:oil"));
        assertEquals(0, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
    }
}
