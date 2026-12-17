package com.transitera.trera;

import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.network.TransitStatusView;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.DroneAnimation;
import com.transitera.trera.core.DroneFlight;
import com.transitera.trera.core.DroneStationLayout;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.RfChipTier;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitPhase;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DroneUpgradeTest {
    private static final BlockPos3i PAD = new BlockPos3i(0, 64, 0);
    private static final BlockPos3i FAR = new BlockPos3i(25_000_000, 92, -12_345);
    private static final UpgradeSummary RIFT = UpgradeSummary.fromItemCounts(
            Map.of(LogisticsConstants.UPGRADE_DIMENSION_RIFT, 1));
    private final VirtualTransitEngine home = station("minecraft:overworld", PAD);
    private final VirtualTransitEngine away = station("minecraft:the_nether", FAR);
    private final Bridge bridge = new Bridge();

    private static VirtualTransitEngine station(String dimension, BlockPos3i pos) {
        StationRegistry registry = new StationRegistry(dimension);
        registry.register(pos, StationType.CARGO_STATION, "Depot", null);
        return new VirtualTransitEngine(registry);
    }

    private static VirtualTransitEngine.DroneDispatchRequest request(
            BlockPos3i target, UpgradeSummary upgrades, RfChipTier chip, long fe, int batteries,
            VehicleKind kind, boolean autoReturn) {
        return new VirtualTransitEngine.DroneDispatchRequest(UUID.randomUUID(), kind, PAD, 0,
                target, autoReturn, true, chip, upgrades, fe, batteries, EnergyPriority.FE_FIRST,
                (x, z) -> {
                    if (target.equals(FAR)) {
                        fail("Rift must not sample terrain between dimensions");
                    }
                    return 64;
                });
    }

    private class Bridge implements VirtualTransitEngine.TransitWorldBridge {
        boolean loaded = true;
        boolean canPay;
        int crossings;
        int payments;
        int unloads;

        @Override public boolean isChunkLoaded(int x, int z) { return loaded; }
        @Override public boolean isRiftAscentLoaded(TransitRecord flight) { return true; }
        @Override public void crossRift(TransitRecord flight) { crossings++; }
        @Override public VirtualTransitEngine riftEngine(String dimension) {
            assertEquals("minecraft:overworld", dimension);
            return home;
        }
        @Override public boolean tryUnloadAtTarget(TransitRecord flight) {
            assertTrue(loaded);
            unloads++;
            return true;
        }
        @Override public boolean tryPayReturnAtTarget(TransitRecord flight, EnergyCost price) {
            assertEquals(new EnergyCost(56_000, 10), price);
            if (canPay) {
                payments++;
            }
            return canPay;
        }
    }

    @Test
    void amplifierDoublesInstalledRangeAtEachStepAndSurchargesTheActualBand() {
        for (int n = 0; n <= 5; n++) {
            UpgradeSummary upgrades = UpgradeSummary.fromItemCounts(
                    Map.of(LogisticsConstants.UPGRADE_SIGNAL_AMPLIFIER, n));
            int active = Math.min(4, n);
            int limit = 256 << active;
            for (int distance : new int[]{128, limit, limit + 1}) {
                BlockPos3i pos = new BlockPos3i(distance, 64, 0);
                home.stationRegistry().register(pos, StationType.CARGO_STATION, "", null);
                var res = home.dispatchDrone(request(pos, upgrades, RfChipTier.TIER_1,
                        500_000, 0, VehicleKind.STANDARD_DRONE, false));
                if (distance > limit) {
                    assertEquals(DispatchFailure.OUT_OF_RF_RANGE, res.failure());
                } else {
                    assertTrue(res.isSuccess());
                    long base = distance == 128 ? 3200 : new long[]{3200, 8000, 28000, 42000, 70000}[active];
                    assertEquals(base * (4 + active) / 4, res.payment().feToSpend());
                    home.cancelTransit(res.transit().id());
                }
            }
        }
        var custom = RfChipSpec.builder("addon:radio", "addon:radio").maxRange(300_000_000)
                .energyCostMultiplier(0.5).build();
        assertEquals(Integer.MAX_VALUE, UpgradeSummary.amplify(custom, 4).maxRange());
        assertEquals(1, UpgradeSummary.amplify(custom, 4).energyCostMultiplier());
        assertEquals(300_000_000, custom.maxRange());
    }

    @Test
    void failedRiftsDoNotReserveOrCreateFlightsAndDoNotBypassLocalRange() {
        var standard = VehicleKind.STANDARD_DRONE;
        var chip = RfChipTier.TIER_1;
        assertEquals(DispatchFailure.NO_DIMENSION_RIFT, home.dispatchDrone(
                request(FAR, UpgradeSummary.EMPTY, chip, 56_000, 0, standard, false), null, false, away).failure());
        assertEquals(DispatchFailure.NO_RF_CHIP, home.dispatchDrone(
                request(FAR, RIFT, RfChipTier.NONE, 56_000, 0, standard, false), null, false, away).failure());
        assertEquals(DispatchFailure.INSUFFICIENT_ENERGY, home.dispatchDrone(
                request(FAR, RIFT, chip, 55_999, 9, standard, false), null, false, away).failure());
        assertEquals(6, away.stationRegistry().freeBays(FAR));
        away.stationRegistry().setDockedBayMask(FAR, 63);
        assertEquals(DispatchFailure.TARGET_BAY_FULL, home.dispatchDrone(
                request(FAR, RIFT, chip, 56_000, 0, standard, false), null, false, away).failure());
        assertTrue(away.activeTransits().isEmpty());
        home.stationRegistry().register(FAR, StationType.CARGO_STATION, "Local", null);
        assertEquals(DispatchFailure.OUT_OF_RF_RANGE, home.dispatchDrone(
                request(FAR, RIFT, chip, 56_000, 0, standard, false)).failure());
    }

    @Test
    void heavyRiftAcceptsBatteriesAndCancellingReleasesOnlyTheRemotePad() {
        away.stationRegistry().register(PAD, StationType.CARGO_STATION, "Same XYZ", null);
        var res = home.dispatchDrone(request(PAD, RIFT, RfChipTier.TIER_1,
                111_999, 20, VehicleKind.HEAVY_DRONE, false), null, true, away);
        assertTrue(res.isSuccess());
        assertEquals(20, res.payment().batteriesToSpend());
        assertEquals(0, res.payment().feToSpend());
        assertEquals(5, away.stationRegistry().freeBays(PAD));
        assertEquals(6, home.stationRegistry().freeBays(PAD));
        assertTrue(away.cancelTransit(res.transit().id()));
        assertEquals(6, away.stationRegistry().freeBays(PAD));
    }

    @Test
    void expandedDroneInventoryKeepsAllSlotsClearOfTheSwapButton() {
        assertEquals(66, DroneStationLayout.CARGO.machineSlots);
        var bank = DroneStationLayout.ENERGY;
        assertEquals(30, bank.zoneSize);
        assertEquals(60, bank.chip);
        assertEquals(61, bank.bays);
        assertEquals(67, bank.fuel);
        assertEquals(68, bank.upgrades);
        assertEquals(72, bank.machineSlots);
        for (int i = 0; i < bank.chip; i++) {
            assertTrue(bank.cargoX(i) + 16 <= bank.swapX || bank.cargoX(i) >= bank.swapX + 16);
            assertTrue(bank.cargoY(i) >= 87 && bank.cargoY(i) + 16 < 141);
            for (int j = 0; j < i; j++) {
                assertTrue(Math.abs(bank.cargoX(i) - bank.cargoX(j)) >= 18
                        || Math.abs(bank.cargoY(i) - bank.cargoY(j)) >= 18);
            }
        }
    }

    @Test
    void energyRoutesRejectMixedTerminalsBeforeReservingABay() {
        var registry = home.stationRegistry();
        var receiver = new BlockPos3i(10, 64, 0);
        registry.register(receiver, StationType.ENERGY_STATION, "", null);
        var ordinary = request(receiver, UpgradeSummary.EMPTY, RfChipTier.TIER_1, 3200, 0,
                VehicleKind.STANDARD_DRONE, false);
        assertEquals(DispatchFailure.TARGET_NOT_FOUND, home.dispatchDrone(ordinary).failure());
        assertEquals(6, registry.freeBays(receiver));
        registry.register(PAD, StationType.ENERGY_STATION, "", null);
        var rift = request(FAR, RIFT, RfChipTier.TIER_1, 56000, 0, VehicleKind.STANDARD_DRONE, false);
        assertEquals(DispatchFailure.TARGET_NOT_FOUND, home.dispatchDrone(rift, null, false, away).failure());
        assertEquals(6, away.stationRegistry().freeBays(FAR));
        assertEquals(receiver, registry.listReachableDroneTargets(PAD, RfChipTier.TIER_1).get(0).pos());
        assertTrue(home.dispatchDrone(ordinary).isSuccess());
        assertEquals(5, registry.freeBays(receiver));
    }

    @Test
    void batteryRiftKeepsReservationsAndPaysOnceAcrossRestart() {
        home.stationRegistry().register(PAD, StationType.ENERGY_STATION, "", null);
        away.stationRegistry().register(FAR, StationType.ENERGY_STATION, "", null);
        verifyRiftRoundTrip();
    }

    @Test
    void riftSkipsDistanceAndSurvivesUnloadAndRestartInBothDirections() {
        verifyRiftRoundTrip();
    }

    private void verifyRiftRoundTrip() {
        var res = home.dispatchDrone(request(FAR, RIFT, RfChipTier.TIER_1, 56_000, 0,
                VehicleKind.STANDARD_DRONE, true), null, false, away);
        assertTrue(res.isSuccess());
        assertEquals(56_000, res.payment().feToSpend());
        UUID id = res.transit().id();
        assertTrue(home.activeTransits().isEmpty());
        bridge.loaded = false;
        for (int i = 1; i <= 59; i++) {
            away.tick(bridge);
        }
        away.loadSnapshots(away.captureSnapshots());
        var flight = away.getTransit(id).orElseThrow();
        assertTrue(flight.isRiftAscent());
        assertEquals(37, TransitStatusView.fromTransitRecord("minecraft:the_nether", flight).estimatedTicksRemaining());
        assertEquals(0, bridge.crossings);
        assertEquals(5, away.stationRegistry().freeBays(FAR));
        away.tick(bridge);
        assertFalse(flight.isRiftAscent());
        assertEquals(1, bridge.crossings);
        assertEquals(FAR.x() + 0.2, flight.currentPos().x(), 0.001);
        for (int i = 0; i < 60; i++) {
            away.tick(bridge);
        }
        assertEquals(TransitPhase.ARRIVED_UNLOADING, flight.phase());
        assertEquals(0, bridge.unloads);
        bridge.loaded = true;
        away.tick(bridge);
        assertEquals(TransitPhase.WAITING_RETURN_ENERGY, flight.phase());
        assertEquals(6, home.stationRegistry().freeBays(PAD));
        bridge.canPay = true;
        home.stationRegistry().setDockedBayMask(PAD, 63);
        away.tick(bridge);
        assertEquals(0, bridge.payments);
        home.stationRegistry().setDockedBayMask(PAD, 31);
        away.tick(bridge);
        assertTrue(away.activeTransits().isEmpty());
        assertEquals(6, away.stationRegistry().freeBays(FAR));
        home.loadSnapshots(home.captureSnapshots());
        assertEquals(0, home.stationRegistry().freeBays(PAD));
        for (int i = 0; i < 95; i++) {
            home.tick(bridge);
        }
        var report = home.tick(bridge);
        assertEquals(1, report.completed().size());
        assertEquals(5, report.completed().get(0).finalBay());
        assertTrue(home.activeTransits().isEmpty());
        assertEquals(1, home.stationRegistry().freeBays(PAD));
        assertEquals(1, bridge.payments);
        assertEquals(1, bridge.unloads);
        assertEquals(2, bridge.crossings);
    }

    @Test
    void localFlightEasesAtPadsAndMaintainsCruiseSpeed() {
        var target = new BlockPos3i(80, 64, 0);
        home.stationRegistry().register(target, StationType.CARGO_STATION, "", null);
        var flight = home.dispatchDrone(request(target, UpgradeSummary.EMPTY, RfChipTier.TIER_1,
                3200, 0, VehicleKind.STANDARD_DRONE, false)).transit();
        assertEquals(0, DroneFlight.deployment(flight));
        double maxSpeed = 0;
        double lastSpeed = 0;
        for (int i = 0; i < 240 && flight.phase().isMoving(); i++) {
            var previous = flight.currentPos();
            home.tick(bridge);
            lastSpeed = previous.distanceTo(flight.currentPos());
            if (i == 0) {
                assertTrue(lastSpeed > 0 && lastSpeed < 0.05);
            }
            maxSpeed = Math.max(maxSpeed, lastSpeed);
        }
        assertEquals(0.8, maxSpeed, 1e-6);
        assertTrue(lastSpeed < 0.05);
        assertEquals(TransitPhase.COMPLETED, flight.phase());
        assertEquals(0, DroneFlight.deployment(flight));
        var animation = new DroneAnimation();
        animation.tick(0, 0, false);
        assertEquals(DroneFlight.PARKED_SCALE, animation.pose(1, 45, false).scale());
        animation.tick(1, .8, false);
        assertEquals(1, animation.pose(1, 45, false).scale());
        assertEquals(135, animation.pose(1, 45, false).turn());
        assertTrue(animation.pose(0.5f, 45, false).rotorTime() < animation.pose(1, 45, false).rotorTime());
    }
}
