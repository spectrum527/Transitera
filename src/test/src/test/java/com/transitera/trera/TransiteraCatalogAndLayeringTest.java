package com.transitera.trera;

import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.TransiteraExtensionContext;
import com.transitera.trera.api.TransiteraExtensionProvider;
import com.transitera.trera.api.TransiteraExtensions;
import com.transitera.trera.api.catalog.BatteryFuelSpec;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.api.catalog.LogisticsUpgradeSpec;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.StationTypeSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.api.event.DispatchEvent;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.EnergyCostCalculator;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.core.VehicleKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests Layer 1 open catalogs, ServiceLoader SPI discovery & reload idempotency, 4-layer override
 * precedence ({@code built-in < SPI/API < datapack < config}), custom RF chips, custom upgrades,
 * custom battery fuels, and {@link LogisticsConfig} clamping & live integration.
 */
class TransiteraCatalogAndLayeringTest {

    @BeforeEach
    void setUp() {
        TransiteraApi.resetToDefaults();
        TestHighPrioritySpiProvider.resetLog();
    }

    @AfterEach
    void tearDown() {
        TransiteraApi.resetToDefaults();
        TestHighPrioritySpiProvider.resetLog();
    }

    @Test
    void serviceLoaderDiscoversProvidersInPriorityOrderAndReloadAllAvoidsListenerDuplication() {
        int discovered = TransiteraApi.discoverExtensions();
        assertEquals(2, discovered);

        // Priority 10 runs strictly before priority 50 despite reverse listing in META-INF/services
        assertEquals(
                List.of(TestHighPrioritySpiProvider.PROVIDER_ID, TestStandardSpiProvider.PROVIDER_ID),
                TestHighPrioritySpiProvider.INVOCATION_LOG
        );
        assertEquals(
                List.of(TestHighPrioritySpiProvider.PROVIDER_ID, TestStandardSpiProvider.PROVIDER_ID),
                TransiteraApi.loadedExtensionIds()
        );

        // Second discoverOnce() is strictly idempotent
        assertEquals(0, TransiteraApi.discoverExtensions());
        assertEquals(2, TestHighPrioritySpiProvider.INVOCATION_LOG.size());

        // Later-running standard SPI provider upgraded shared chip range to 4096
        RfChipSpec sharedChip = TransiteraApi.rfChips().get(TestHighPrioritySpiProvider.SHARED_CHIP_ID).orElseThrow();
        assertEquals(4096, sharedChip.maxRange());
        assertEquals(0.85, sharedChip.energyCostMultiplier(), 1e-9);
        assertTrue(TransiteraApi.vehicles().get("test:spi_courier").isPresent());
        assertTrue(TransiteraApi.stationTypes().get("test:sky_depot").isPresent());

        // DispatchEvent.Pre listener registered via SPI context fires exactly once
        assertEquals(1, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
        TransiteraApi.events().post(new DispatchEvent.Pre(
                "minecraft:overworld", BlockPos3i.ZERO, new BlockPos3i(10, 64, 0),
                VehicleSpecRegistry.STANDARD_DRONE_ID, VehicleKind.STANDARD_DRONE,
                false, false, new EnergyCost(800.0, 1), 0.80));
        assertEquals(1, TestHighPrioritySpiProvider.DISPATCH_PRE_CALLS.get());

        // Programmatic provider participates in reloadAll() too and faulty providers are isolated
        List<String> errors = new ArrayList<>();
        TransiteraExtensions.registerProvider(new TransiteraExtensionProvider() {
            @Override
            public String providerId() {
                return "test:programmatic_faulty";
            }

            @Override
            public int priority() {
                return 25;
            }

            @Override
            public void register(TransiteraExtensionContext context) {
                throw new IllegalStateException("simulated addon failure");
            }
        }, (id, err) -> errors.add(id));
        assertEquals(List.of("test:programmatic_faulty"), errors);

        // reloadAll() cleans previous SPI subscriptions and re-applies cleanly without duplicating listeners
        int reloaded = TransiteraApi.reloadExtensions((id, err) -> errors.add(id));
        assertEquals(2, reloaded);
        assertEquals(1, TransiteraApi.events().listenerCount(DispatchEvent.Pre.class));
        TransiteraApi.events().post(new DispatchEvent.Pre(
                "minecraft:overworld", BlockPos3i.ZERO, new BlockPos3i(10, 64, 0),
                VehicleSpecRegistry.STANDARD_DRONE_ID, VehicleKind.STANDARD_DRONE,
                false, false, new EnergyCost(800.0, 1), 0.80));
        assertEquals(2, TestHighPrioritySpiProvider.DISPATCH_PRE_CALLS.get());
    }

    @Test
    void fourLayerPrecedenceEnforcesBuiltInLessThanSpiLessThanDatapackLessThanConfig() {
        String id = VehicleSpecRegistry.STANDARD_DRONE_ID;

        // Layer 0: BUILT_IN
        assertEquals(Optional.of(RegistrationLayer.BUILT_IN), TransiteraApi.vehicles().layerOf(id));
        assertEquals(0.80, TransiteraApi.vehicles().fromVehicleKind(VehicleKind.STANDARD_DRONE).baseSpeed(), 1e-9);

        // Layer 1: SPI_API overrides BUILT_IN
        VehicleSpec spiSpec = VehicleSpecRegistry.BUILTIN_STANDARD_DRONE.toBuilder().baseSpeed(0.95).build();
        TransiteraApi.vehicles().register(spiSpec);
        assertEquals(Optional.of(RegistrationLayer.SPI_API), TransiteraApi.vehicles().layerOf(id));
        assertEquals(0.95, TransiteraApi.vehicles().fromVehicleKind(VehicleKind.STANDARD_DRONE).baseSpeed(), 1e-9);

        // Layer 2: DATAPACK overrides SPI_API
        VehicleSpec datapackSpec = VehicleSpecRegistry.BUILTIN_STANDARD_DRONE.toBuilder().baseSpeed(1.20).build();
        TransiteraApi.vehicles().registerDatapack(datapackSpec);
        assertEquals(Optional.of(RegistrationLayer.DATAPACK), TransiteraApi.vehicles().layerOf(id));
        assertEquals(1.20, TransiteraApi.vehicles().fromVehicleKind(VehicleKind.STANDARD_DRONE).baseSpeed(), 1e-9);

        // Layer 3: CONFIG overrides DATAPACK
        VehicleSpec configSpec = VehicleSpecRegistry.BUILTIN_STANDARD_DRONE.toBuilder().baseSpeed(1.50).build();
        TransiteraApi.vehicles().registerConfig(configSpec);
        assertEquals(Optional.of(RegistrationLayer.CONFIG), TransiteraApi.vehicles().layerOf(id));
        assertEquals(1.50, TransiteraApi.vehicles().fromVehicleKind(VehicleKind.STANDARD_DRONE).baseSpeed(), 1e-9);

        // beginDatapackReload() clears DATAPACK and CONFIG while preserving SPI_API and BUILT_IN!
        TransiteraApi.beginDatapackReload();
        assertEquals(Optional.of(RegistrationLayer.SPI_API), TransiteraApi.vehicles().layerOf(id));
        assertEquals(0.95, TransiteraApi.vehicles().fromVehicleKind(VehicleKind.STANDARD_DRONE).baseSpeed(), 1e-9);

        // Disabling in DATAPACK hides SPI/BUILT_IN until CONFIG re-enables or reload clears it
        TransiteraApi.vehicles().disable(RegistrationLayer.DATAPACK, id);
        assertTrue(TransiteraApi.vehicles().get(id).isEmpty());
        assertTrue(TransiteraApi.vehicles().layerOf(id).isEmpty());
        TransiteraApi.vehicles().registerConfig(configSpec);
        assertEquals(Optional.of(RegistrationLayer.CONFIG), TransiteraApi.vehicles().layerOf(id));
        assertEquals(1.50, TransiteraApi.vehicles().get(id).orElseThrow().baseSpeed(), 1e-9);
    }

    @Test
    void customVehicleAndStationTypeSpecsResolveByItemAndBlockId() {
        VehicleSpec airship = VehicleSpec.builder("addon:cargo_airship", "addon:airship_item", "addon:airship_dock")
                .entityTypeId("addon:cargo_airship_entity")
                .cargoSlots(108)
                .baseSpeed(0.45)
                .energyMultiplier(2.5)
                .airborne(true)
                .rideableWhenDocked(true)
                .metadata("tier", "heavy_air")
                .build();
        StationTypeSpec dock = StationTypeSpec.builder("addon:airship_dock", "addon:airship_dock_block")
                .displayTypeId("block.addon.airship_dock")
                .maxBays(2)
                .supportedVehicleIds(Set.of("addon:cargo_airship"))
                .waterBerthRequired(false)
                .metadata("category", "aviation")
                .build();

        TransiteraApi.vehicles().register(airship);
        TransiteraApi.stationTypes().register(dock);

        assertEquals(Optional.of(airship), TransiteraApi.vehicles().findByItemId("addon:airship_item"));
        assertTrue(TransiteraApi.vehicles().isRegisteredVehicleItem("addon:airship_item"));
        assertEquals(List.of(airship), TransiteraApi.vehicles().findByStationType("addon:airship_dock"));
        assertEquals(Optional.of(dock), TransiteraApi.stationTypes().findByBlockId("addon:airship_dock_block"));
        assertTrue(TransiteraApi.stationTypes().supportsVehicle("addon:airship_dock", "addon:cargo_airship"));
        assertFalse(TransiteraApi.stationTypes().supportsVehicle("addon:airship_dock", VehicleSpecRegistry.ELECTRIC_CARGO_BOAT_ID));
    }

    @Test
    void customRfChipsSupportTierIvExtendedRangeUnlimitedAndCrossDimensionWithDiscount() {
        RfChipSpec tier4 = RfChipSpec.builder("addon:rf_chip_4", "addon:rf_chip_4")
                .tierIndex(4)
                .maxRange(2048)
                .energyCostMultiplier(0.80)
                .crossDimension(false)
                .build();
        RfChipSpec quantum = RfChipSpec.builder("addon:quantum_chip", "addon:quantum_chip")
                .tierIndex(5)
                .unlimitedRange()
                .energyCostMultiplier(0.50)
                .crossDimension(true)
                .build();

        TransiteraApi.rfChips().register(tier4);
        TransiteraApi.rfChips().register(quantum);

        assertEquals(Optional.of(tier4), TransiteraApi.rfChips().findByItemId("addon:rf_chip_4"));
        assertTrue(quantum.isUnlimitedRange());
        assertTrue(quantum.canReach(5_000_000));
        assertTrue(quantum.canReach("minecraft:overworld", BlockPos3i.ZERO, "minecraft:the_nether", new BlockPos3i(500, 64, 500)));
        assertFalse(tier4.canReach("minecraft:overworld", BlockPos3i.ZERO, "minecraft:the_nether", BlockPos3i.ZERO));

        // Distance 1500 is reachable by Tier IV (2048m): 1 extra band above 1024 -> base 7000 + 3500 = 10500 EU, 8 bats; * 0.80 discount = 8400 EU, 7 bats
        var tier4Calc = EnergyCostCalculator.droneCost(VehicleKind.STANDARD_DRONE, 1500, tier4);
        assertTrue(tier4Calc.isValid());
        assertEquals(8_400.0, tier4Calc.cost().euCost(), 1e-6);
        assertEquals(7, tier4Calc.cost().batteryCost());

        // Out of range for Tier IV (2049m)
        var outOfRange = EnergyCostCalculator.droneCost(VehicleKind.STANDARD_DRONE, 2049, tier4);
        assertFalse(outOfRange.isValid());
        assertEquals(DispatchFailure.OUT_OF_RF_RANGE, outOfRange.failure());

        // Unlimited Quantum chip reaches 2049m with 50% energy discount
        var quantumCalc = EnergyCostCalculator.droneCost(VehicleKind.STANDARD_DRONE, 2049, quantum);
        assertTrue(quantumCalc.isValid());
        // 2049 -> 2 extra bands above 1024 -> base 7000 + 2*3500 = 14000 EU, 5 + 6 = 11 bats; * 0.50 = 7000 EU, 6 bats
        assertEquals(7_000.0, quantumCalc.cost().euCost(), 1e-6);
        assertEquals(6, quantumCalc.cost().batteryCost());

        // StationRegistry open RfChipSpec query finds targets beyond 1024m
        StationRegistry registry = new StationRegistry("minecraft:overworld");
        BlockPos3i origin = new BlockPos3i(0, 64, 0);
        BlockPos3i far = new BlockPos3i(1500, 64, 0);
        BlockPos3i ultraFar = new BlockPos3i(5000, 64, 0);
        registry.register(origin, StationType.CARGO_STATION, "Hub", null);
        registry.register(far, StationType.CARGO_STATION, "Outpost 1500", null);
        registry.register(ultraFar, StationType.CARGO_STATION, "Outpost 5000", null);

        assertEquals(1, registry.listReachableDroneTargets(origin, tier4).size());
        assertEquals(2, registry.listReachableDroneTargets(origin, quantum).size());
    }

    @Test
    void customLogisticsUpgradesIntegrateWithUpgradeSummaryAndLosslessEvaluator() {
        LogisticsUpgradeSpec quantumCore = LogisticsUpgradeSpec.builder("addon:quantum_core", "addon:quantum_core")
                .transformerTiers(2)
                .energyStorageBonusEu(25_000.0)
                .overclocker(16, 0.20)
                .advancedEjector(true)
                .chunkLoader(2, 4.5)
                .build();
        TransiteraApi.upgrades().register(quantumCore);

        assertTrue(UpgradeSummary.isSupportedUpgrade("addon:quantum_core"));
        assertTrue(UpgradeSummary.supportedUpgradeIds().contains("addon:quantum_core"));
        assertEquals(10, UpgradeSummary.supportedUpgradeIds().size());

        UpgradeSummary summary = UpgradeSummary.fromItemIds(List.of("addon:quantum_core"));
        assertEquals(2, summary.transformerCount());
        assertEquals(3, summary.inputTier()); // 1 + 2 = HV
        assertEquals(512, summary.packetLimitEu());
        assertTrue(summary.hasEjector());
        assertTrue(summary.hasAdvancedEjector());
        assertTrue(summary.hasChunkLoader());

        // Lossless evaluator preserves exact 25,000 EU bonus, radius 2, and custom standby drain 4.5 EU/t
        UpgradeSummary.EvaluatedUpgrades evaluated = UpgradeSummary.evaluate(Map.of("addon:quantum_core", 1));
        assertEquals(39_400.0, evaluated.maxCapacityEu(), 1e-9);
        assertEquals(3, evaluated.inputTier());
        assertEquals(20, evaluated.transferRatePerTick()); // 4 + 16
        assertEquals(1.20, evaluated.speedMultiplier(), 1e-9);
        assertEquals(2, evaluated.chunkLoaderRadius());
        assertEquals(4.5, evaluated.chunkLoaderStandbyDrainEuPerTick(), 1e-9);
        assertFalse(evaluated.shouldChunkLoad(4.0));
        assertTrue(evaluated.shouldChunkLoad(4.5));

        // Config override adjusts built-in chunk loader standby drain cleanly
        TransiteraApi.applyConfig(LogisticsConfig.builder().chunkLoaderStandbyEuPerTick(5.0).build());
        UpgradeSummary builtinLoader = UpgradeSummary.fromItemIds(List.of(LogisticsConstants.UPGRADE_CHUNK_LOADING));
        assertEquals(5.0, builtinLoader.chunkLoaderStandbyDrainEuPerTick(), 1e-9);
        assertFalse(builtinLoader.shouldChunkLoad(4.9));
        assertTrue(builtinLoader.shouldChunkLoad(5.0));
    }

    @Test
    void batteryFuelRegistrySupportsBuiltInsTagsAndAddonHighDensityCells() {
        assertEquals(1, TransiteraApi.batteryFuels().batteryEquivalentOf("mhera:single_use_battery", null));
        assertEquals(0, TransiteraApi.batteryFuels().batteryEquivalentOf("minecraft:iron_ingot", null));

        // Tag-based item matching #trera:single_use_batteries
        assertEquals(1, TransiteraApi.batteryFuels().batteryEquivalentOf(
                "addon:modpack_battery",
                (item, tag) -> item.equals("addon:modpack_battery") && tag.equals("trera:single_use_batteries")));

        // Custom dense cell worth 4 battery credits (6000 EU equivalent)
        TransiteraApi.batteryFuels().register(BatteryFuelSpec.forItem("addon:lithium_cell", 4, 6_000.0));
        assertEquals(4, TransiteraApi.batteryFuels().batteryEquivalentOf("addon:lithium_cell", null));
        assertTrue(TransiteraApi.batteryFuels().isBatteryFuel("addon:lithium_cell", null));
    }

    @Test
    void logisticsConfigClampsInvalidValuesAndDrivesLiveCostAndTerminalMath() {
        LogisticsConfig clamped = new LogisticsConfig(
                Double.NaN,         // -> 1.0
                -5.0,               // -> 0.1
                999_999.0,          // -> 10_000.0
                Double.POSITIVE_INFINITY, // -> 2.0
                -10.0,              // -> 0.0
                10,                 // -> 256
                -100.0,             // -> 0.0
                -5,                 // -> 0
                Double.NaN,         // -> 800.0
                2_000.0,
                7_000.0,
                false,
                false
        );

        assertEquals(1.0, clamped.energyCostMultiplier(), 1e-9);
        assertEquals(LogisticsConfig.MIN_SPEED_MULTIPLIER, clamped.speedMultiplier(), 1e-9);
        assertEquals(LogisticsConfig.MAX_STANDBY_EU_PER_TICK, clamped.chunkLoaderStandbyEuPerTick(), 1e-9);
        assertEquals(LogisticsConstants.COMM_BASE_STANDBY_EU_PER_TICK, clamped.commBaseStandbyEuPerTick(), 1e-9);
        assertEquals(0.0, clamped.terminalDispatchCostEu(), 1e-9);
        assertEquals(LogisticsConfig.MIN_WATER_PATHFIND_MAX_NODES, clamped.waterPathfindMaxNodes());
        assertEquals(0.0, clamped.defaultBoatOneWayEu(), 1e-9);
        assertEquals(0, clamped.defaultBoatOneWayBatteries());
        assertEquals(LogisticsConstants.DRONE_BAND_1_EU, clamped.droneBand1Eu(), 1e-9);
        assertFalse(clamped.allowCustomFluidWaterways());
        assertFalse(clamped.enableMoneteraBridge());

        // Apply live tuned config and verify EnergyCostCalculator + EnergyUnits honor it
        TransiteraApi.applyConfig(LogisticsConfig.builder()
                .energyCostMultiplier(0.5)
                .terminalDispatchCostEu(250.0)
                .defaultBoatOneWayEu(4_000.0)
                .defaultBoatOneWayBatteries(4)
                .build());

        EnergyCost boatOneWay = EnergyCostCalculator.boatCost(false);
        assertEquals(2_000.0, boatOneWay.euCost(), 1e-9); // 4000 * 0.5
        assertEquals(2, boatOneWay.batteryCost());       // 4 * 0.5

        assertFalse(EnergyUnits.canAffordTerminalDispatch(200.0));
        assertTrue(EnergyUnits.canAffordTerminalDispatch(250.0));
        assertEquals(750.0, EnergyUnits.deductTerminalDispatch(1_000.0), 1e-9);
    }
}
