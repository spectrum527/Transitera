package com.transitera.trera;

import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.UpgradeSummary;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpgradeSummaryTest {

    @Test
    void batteryStationReachesCableRateWithoutChangingFreightStations() {
        int[] rates = {512, 2048, 8192, 32768, 131072};
        for (int count : List.of(0, 1, 2, 3, 4, 5, 64)) {
            var modules = Map.of(LogisticsConstants.UPGRADE_TRANSFORMER, count);
            var energy = UpgradeSummary.evaluate(modules, StationType.ENERGY_STATION);
            int tier = Math.min(count, 4);
            assertEquals(tier, energy.ioUpgrades());
            assertEquals(rates[tier], energy.inputFePerTick());
            assertEquals(rates[tier], energy.summary().inputFePerTick(StationType.ENERGY_STATION));
            assertEquals(131072, energy.maxCapacityFe());
            for (var type : List.of(StationType.SMART_PORT, StationType.CARGO_STATION)) {
                var normal = UpgradeSummary.evaluate(modules, type);
                assertEquals(rates[tier] / 4, normal.inputFePerTick());
                assertEquals(57600, normal.maxCapacityFe());
            }
        }
        var combined = UpgradeSummary.evaluate(Map.of(LogisticsConstants.UPGRADE_TRANSFORMER, 4,
                LogisticsConstants.UPGRADE_ENERGY_STORAGE, 2), StationType.ENERGY_STATION);
        assertEquals(211072, combined.maxCapacityFe());
        assertEquals(131072, combined.inputFePerTick());
    }

    @Test
    void allBuiltInSupportedUpgradeIdsAreRecognized() {
        List<String> expectedIds = List.of(
                "mhera:transformer_upgrade",
                "mhera:energy_storage_upgrade",
                "mhera:overclocker_upgrade",
                "mhera:ejector_upgrade",
                "mhera:advanced_ejector_upgrade",
                "mhera:pulling_upgrade",
                "mhera:advanced_pulling_upgrade",
                "mhera:redstone_inverter_upgrade",
                "trera:chunk_loading_upgrade",
                "trera:dimension_rift_upgrade",
                "trera:signal_amplifier_upgrade"
        );

        assertEquals(11, UpgradeSummary.supportedUpgradeIds().size());
        for (String id : expectedIds) {
            assertTrue(UpgradeSummary.isSupportedUpgrade(id), "Expected supported upgrade: " + id);
        }

        UpgradeSummary allBuiltIn = UpgradeSummary.fromItemIds(expectedIds);
        assertEquals(1, allBuiltIn.transformerCount());
        assertEquals(1, allBuiltIn.energyStorageCount());
        assertEquals(1, allBuiltIn.overclockerCount());
        assertEquals(1, allBuiltIn.ejectorCount());
        assertEquals(1, allBuiltIn.advancedEjectorCount());
        assertEquals(1, allBuiltIn.pullingCount());
        assertEquals(1, allBuiltIn.advancedPullingCount());
        assertEquals(1, allBuiltIn.redstoneInverterCount());
        assertEquals(1, allBuiltIn.chunkLoadingCount());
        assertEquals(11, allBuiltIn.totalUpgradeCount());
    }

    @Test
    void unsupportedItemsAreRejectedAndIgnored() {
        assertFalse(UpgradeSummary.isSupportedUpgrade(null));
        assertFalse(UpgradeSummary.isSupportedUpgrade(""));
        assertFalse(UpgradeSummary.isSupportedUpgrade("minecraft:diamond"));
        assertFalse(UpgradeSummary.isSupportedUpgrade(LogisticsConstants.SINGLE_USE_BATTERY_ID));
        assertFalse(UpgradeSummary.isSupportedUpgrade(LogisticsConstants.RF_CHIP_1_ID));
        assertFalse(UpgradeSummary.isSupportedUpgrade("mhera:fluid_ejector_upgrade"));

        UpgradeSummary summary = UpgradeSummary.fromItemCounts(Map.of(
                "minecraft:hopper", 4,
                "mhera:single_use_battery", 16,
                "trera:rf_chip_3", 1,
                "mhera:transformer_upgrade", 2
        ));
        assertEquals(2, summary.transformerCount());
        assertEquals(2, summary.totalUpgradeCount());
    }

    @Test
    void emptySummaryMatchesBaseStationRatings() {
        UpgradeSummary empty = UpgradeSummary.EMPTY;
        assertEquals(57_600.0, empty.maxCapacityFe(), 1e-9);
        assertEquals(0, empty.ioUpgrades());
        assertEquals(128, empty.inputFePerTick());
        assertFalse(empty.hasChunkLoader());
        assertEquals(0.0, empty.chunkLoaderStandbyDrainFePerTick(), 1e-9);
        assertFalse(empty.shouldChunkLoad(57_600.0));
        assertFalse(empty.invertRedstone());
        assertTrue(empty.isRedstoneTriggered(true));
        assertFalse(empty.isRedstoneTriggered(false));
        assertEquals(4, empty.transferRatePerTick());
        assertEquals(1.0, empty.speedMultiplier(), 1e-9);
        assertFalse(empty.hasEjector());
        assertFalse(empty.hasPulling());
    }

    @Test
    void ioUpgradeThroughputClampsAtFourUpgrades() {
        int[] expectedRates = {128, 512, 2048, 8192, 32768};
        for (int transformers = 0; transformers <= 4; transformers++) {
            UpgradeSummary summary = UpgradeSummary.builder()
                    .add(LogisticsConstants.UPGRADE_TRANSFORMER, transformers)
                    .build();
            assertEquals(transformers, summary.ioUpgrades());
            assertEquals(expectedRates[transformers], summary.inputFePerTick());
        }

        // Clamped at four upgrades (32768 FE/t) even with excessive transformer upgrades
        UpgradeSummary excess = UpgradeSummary.builder()
                .add(LogisticsConstants.UPGRADE_TRANSFORMER, 12)
                .build();
        assertEquals(4, excess.ioUpgrades());
        assertEquals(32768, excess.inputFePerTick());
    }

    @Test
    void energyStorageCapacityScalesLinearly() {
        UpgradeSummary one = UpgradeSummary.builder()
                .add(LogisticsConstants.UPGRADE_ENERGY_STORAGE, 1)
                .build();
        assertEquals(97_600.0, one.maxCapacityFe(), 1e-9);

        UpgradeSummary four = UpgradeSummary.builder()
                .add(LogisticsConstants.UPGRADE_ENERGY_STORAGE, 4)
                .build();
        assertEquals(217_600.0, four.maxCapacityFe(), 1e-9);
    }

    @Test
    void overclockerTransferRateAndSpeedMultiplierScaleAndCapCleanly() {
        UpgradeSummary one = UpgradeSummary.builder().add(LogisticsConstants.UPGRADE_OVERCLOCKER, 1).build();
        assertEquals(12, one.transferRatePerTick());
        assertEquals(1.08, one.speedMultiplier(), 1e-9);

        UpgradeSummary three = UpgradeSummary.builder().add(LogisticsConstants.UPGRADE_OVERCLOCKER, 3).build();
        assertEquals(28, three.transferRatePerTick());
        assertEquals(1.24, three.speedMultiplier(), 1e-9);

        UpgradeSummary five = UpgradeSummary.builder().add(LogisticsConstants.UPGRADE_OVERCLOCKER, 5).build();
        assertEquals(44, five.transferRatePerTick());
        assertEquals(1.40, five.speedMultiplier(), 1e-9);

        UpgradeSummary ten = UpgradeSummary.builder().add(LogisticsConstants.UPGRADE_OVERCLOCKER, 10).build();
        assertEquals(64, ten.transferRatePerTick());
        assertEquals(1.40, ten.speedMultiplier(), 1e-9);
    }

    @Test
    void redstoneInverterFlipsTriggerCondition() {
        UpgradeSummary inverted = UpgradeSummary.fromItemIds(List.of(LogisticsConstants.UPGRADE_REDSTONE_INVERTER));
        assertTrue(inverted.invertRedstone());
        assertTrue(inverted.isRedstoneTriggered(false));
        assertFalse(inverted.isRedstoneTriggered(true));
    }

    @Test
    void chunkLoaderRequiresEightFePerTick() {
        UpgradeSummary loader = UpgradeSummary.fromItemIds(List.of(LogisticsConstants.UPGRADE_CHUNK_LOADING));
        assertTrue(loader.hasChunkLoader());
        assertEquals(8.0, loader.chunkLoaderStandbyDrainFePerTick(), 1e-9);
        assertFalse(loader.shouldChunkLoad(0.0));
        assertFalse(loader.shouldChunkLoad(7.99));
        assertTrue(loader.shouldChunkLoad(8.0));
        assertTrue(loader.shouldChunkLoad(57_600.0));
    }

    @Test
    void ejectorAndPullingFlagsDistinguishStandardAndAdvanced() {
        UpgradeSummary std = UpgradeSummary.fromItemIds(List.of(
                LogisticsConstants.UPGRADE_EJECTOR,
                LogisticsConstants.UPGRADE_PULLING
        ));
        assertTrue(std.hasEjector());
        assertFalse(std.hasAdvancedEjector());
        assertTrue(std.hasPulling());
        assertFalse(std.hasAdvancedPulling());

        UpgradeSummary adv = UpgradeSummary.fromItemIds(List.of(
                LogisticsConstants.UPGRADE_ADVANCED_EJECTOR,
                LogisticsConstants.UPGRADE_ADVANCED_PULLING
        ));
        assertTrue(adv.hasEjector());
        assertTrue(adv.hasAdvancedEjector());
        assertTrue(adv.hasPulling());
        assertTrue(adv.hasAdvancedPulling());
    }

    @Test
    void negativeCountsThrowIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () ->
                new UpgradeSummary(-1, 0, 0, 0, 0, 0, 0, 0, 0));
    }
}
