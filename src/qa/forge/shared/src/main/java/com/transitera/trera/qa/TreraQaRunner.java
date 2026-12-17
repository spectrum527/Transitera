package com.transitera.trera.qa;

import com.machinera.mhera.wrench.WrenchTarget;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.remote.RemoteStationAction;
import com.transitera.trera.api.remote.RemoteStationActionResult;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.api.remote.RemoteStationTarget;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.CommBinding;
import com.transitera.trera.core.CommStationStatus;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.RfChipTier;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TerminalTargetEntry;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.core.TransitPhase;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.forge.block.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.forge.block.CargoStationBlockEntity;
import com.transitera.trera.forge.block.CommBaseStationBlock;
import com.transitera.trera.forge.block.CommBaseStationBlockEntity;
import com.transitera.trera.forge.block.LogisticsPowerBlock;
import com.transitera.trera.forge.block.SmartPortBlock;
import com.transitera.trera.forge.block.SmartPortBlockEntity;
import com.transitera.trera.forge.entity.CargoDroneEntity;
import com.transitera.trera.forge.entity.ElectricCargoBoatEntity;
import com.transitera.trera.forge.gui.AbstractStationMenu;
import com.transitera.trera.forge.gui.CargoStationMenu;
import com.transitera.trera.forge.gui.SmartPortMenu;
import com.transitera.trera.forge.item.OperationTerminalItem;
import com.transitera.trera.forge.network.C2SStationActionPacket;
import com.transitera.trera.forge.util.LogisticsChunkTickets;
import com.transitera.trera.forge.util.TerminalSessionService;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.forge.world.LogisticsLevelManager;
import com.transitera.trera.forge.world.LogisticsSavedData;
import com.transitera.trera.world.AddonTerminals;
import com.transitera.trera.world.DroneStacks;
import java.io.Reader;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Tick-driven live dedicated-server end-to-end verification suite for Transitera (Forge 1.19.2).
 * Runs all 7 verification scenarios across {@code write} and cold-restart {@code read} phases.
 */
final class TreraQaRunner {

    private static final int SURFACE_Y = -58;
    private static final int WATER_Y = -59;

    private static final Path WRITE_REPORT = Path.of("qa-write.properties");
    private static final Path READ_REPORT = Path.of("qa-read.properties");

    private enum Stage {
        INIT,
        // Scenario 1: Registry, Recipes, Machinera Generator + #mhera:cable_connectable + Real FE + Upgrades
        S1_SETUP,
        S1_WAIT_EU,
        // Scenario 2: Waterway Full Lifecycle
        S2_SETUP_AND_BATTERY_DISPATCH,
        S2_WAIT_BOAT_TO_B,
        S2_INVERTER_HOLD_CHECK,
        S2_WAIT_INVERTER_AUTO_DISPATCH,
        S2_WAIT_ROUND_TRIP_RETURN,
        // Scenario 3: Airway Full Lifecycle
        S3_RF_AND_COST_PROBES,
        S3_WAIT_STANDARD_DRONE_12,
        S3_WAIT_HEAVY_DRONE_36,
        S3_BAYS_AND_AUTO_RETURN_START,
        S3_WAIT_BAY_DRONE_AND_RETURN_ARRIVAL,
        S3_WAIT_UNPOWERED_HOLD,
        S3_WAIT_TARGET_PAID_RETURN,
        // Scenario 4: Unloaded-Chunk Virtual Transit
        S4_SETUP_DISTANT,
        S4_WAIT_CHUNKS_UNLOAD,
        S4_WAIT_UNLOADED_TRANSIT_ARRIVAL,
        S4_WAIT_TARGET_LOAD_UNLOAD,
        // Scenario 5: Chunk Loading Upgrade
        S5_SETUP,
        S5_WAIT_HOLD_10_TICKS,
        S5_WAIT_REMOVE_1_TICK,
        S5_WAIT_DEPLETE_3_TICKS,
        S5_WAIT_DEPLETE_RELEASE_1_TICK,
        // Scenario 6: Multi-Vehicle Collision Avoidance
        S6_SETUP_AND_DISPATCH,
        S6_WAIT_COLLISION_COMPLETION,
        // Scenario 8: 2-Zone Isolation, Swap, NBT Migration, Quick-Move & Items-Before-Vehicle Regression
        S8_ZONE_ISOLATION_SETUP,
        S8_ZONE_ISOLATION_VERIFY,
        S8_ITEMS_BEFORE_VEHICLE_SETUP,
        S8_ITEMS_BEFORE_VEHICLE_PLACE,
        S8_ITEMS_BEFORE_VEHICLE_LAUNCH_CHECK,
        S8_ITEMS_BEFORE_VEHICLE_ARRIVAL,
        // Scenario 9: v1.2.0 Comm Base Station, Operation Terminal, Dual FE+FE, EuItem Adapter & Remote Menus
        S9_SETUP,
        S9_WAIT_DRAIN_AND_EU,
        S9_WAIT_REMOTE_DRONE_ARRIVAL,
        // Scenario 7: Cold-Restart Persistence (write phase)
        S7_WRITE_DISPATCH,
        S7_WRITE_MIDFLIGHT_SAVE_AND_HALT,
        // Scenario 7: Cold-Restart Persistence (read phase)
        S7_READ_VERIFY_RELOADED,
        S7_READ_WAIT_COMPLETION,
        DONE
    }

    private final String phase;
    private final TreraQaAssert qa;
    private Stage stage = Stage.INIT;
    private int stageTicks = 0;
    private boolean finished = false;

    // Scenario 1 refs
    private final BlockPos s1GenPos = new BlockPos(10, SURFACE_Y, 0);
    private final BlockPos s1CablePortPos = new BlockPos(11, SURFACE_Y, 0);
    private final BlockPos s1PortPos = new BlockPos(12, SURFACE_Y, 0);
    private final BlockPos s1CableStationPos = new BlockPos(9, SURFACE_Y, 0);
    private final BlockPos s1StationPos = new BlockPos(8, SURFACE_Y, 0);

    // Scenario 2 refs
    private final BlockPos s2PortAPos = new BlockPos(0, WATER_Y, 30);
    private final BlockPos s2PortBPos = new BlockPos(38, WATER_Y, 30);
    private final List<BlockPos> s2PortAContainers = List.of(
            new BlockPos(-1, WATER_Y, 30),
            new BlockPos(0, WATER_Y, 29),
            new BlockPos(0, WATER_Y, 31)
    );
    private final List<BlockPos> s2PortBContainers = List.of(
            new BlockPos(39, WATER_Y, 30),
            new BlockPos(38, WATER_Y, 29),
            new BlockPos(38, WATER_Y, 31)
    );
    private final BlockPos s2PortBRedstonePos = new BlockPos(38, WATER_Y + 1, 30);
    private UUID s2BoatTransitId;
    private Map<Item, Integer> s2ExpectedCargo;
    private boolean s2RidingBlockedChecked = false;
    private Villager s2PreLaunchRider;
    private UUID s2ReturnBoatTransitId;
    private boolean s2PreLaunchRiderMidChecked = false;

    // Scenario 3 refs
    private final BlockPos s3CargoAPos = new BlockPos(0, SURFACE_Y, 70);
    private final BlockPos s3CargoBPos = new BlockPos(48, SURFACE_Y, 70);
    private final List<BlockPos> s3CargoAContainers = List.of(
            new BlockPos(-1, SURFACE_Y, 70),
            new BlockPos(0, SURFACE_Y, 69)
    );
    private final List<BlockPos> s3CargoBContainers = List.of(
            new BlockPos(49, SURFACE_Y, 70),
            new BlockPos(48, SURFACE_Y, 69)
    );
    private UUID s3StdDroneTransitId;
    private UUID s3HeavyDroneTransitId;
    private final BlockPos s3BayOrig1Pos = new BlockPos(0, SURFACE_Y, 82);
    private final BlockPos s3BayOrig2Pos = new BlockPos(4, SURFACE_Y, 82);
    private final BlockPos s3BayTargetPos = new BlockPos(32, SURFACE_Y, 82);
    private UUID s3BayReservedTransitId;
    private final BlockPos s3RetAPos = new BlockPos(0, SURFACE_Y, 94);
    private final BlockPos s3RetBPos = new BlockPos(32, SURFACE_Y, 94);
    private final BlockPos s3RetBChestPos = new BlockPos(33, SURFACE_Y, 94);
    private UUID s3RetTransitId;

    // Scenario 4 refs
    private final BlockPos s4PortAPos = new BlockPos(0, WATER_Y, 120);
    private final BlockPos s4PortBPos = new BlockPos(352, WATER_Y, 120);
    private final List<BlockPos> s4PortAContainers = List.of(new BlockPos(-1, WATER_Y, 120));
    private final List<BlockPos> s4PortBContainers = List.of(
            new BlockPos(353, WATER_Y, 120),
            new BlockPos(352, WATER_Y, 119)
    );
    private final BlockPos s4StationAPos = new BlockPos(0, SURFACE_Y, 132);
    private final BlockPos s4StationBPos = new BlockPos(352, SURFACE_Y, 132);
    private final BlockPos s4StationAChestPos = new BlockPos(-1, SURFACE_Y, 132);
    private final BlockPos s4StationBChestPos = new BlockPos(353, SURFACE_Y, 132);
    private UUID s4BoatTransitId;
    private UUID s4DroneTransitId;
    private boolean s4BoatObservedUnloaded = false;
    private boolean s4DroneObservedUnloaded = false;
    private final List<ChunkPos> s4HeldTempChunks = new ArrayList<>();

    // Scenario 5 refs
    private final BlockPos s5StationPos = new BlockPos(64, SURFACE_Y, 150);

    // Scenario 6 refs
    private final BlockPos s6PortAPos = new BlockPos(0, WATER_Y, -40);
    private final BlockPos s6PortBPos = new BlockPos(44, WATER_Y, -40);
    private final BlockPos s6PortAChestPos = new BlockPos(0, WATER_Y + 1, -40);
    private final BlockPos s6PortBChestPos = new BlockPos(44, WATER_Y + 1, -40);
    private final BlockPos s6DroneAPos = new BlockPos(0, SURFACE_Y, -60);
    private final BlockPos s6DroneBPos = new BlockPos(48, SURFACE_Y, -60);
    private UUID s6BoatABId;
    private UUID s6BoatBAId;
    private final List<UUID> s6DroneIds = new ArrayList<>();
    private double s6MinBoatDist = Double.POSITIVE_INFINITY;
    private boolean s6BoatsPassedEachOther = false;
    private double s6MinDroneCruiseDist = Double.POSITIVE_INFINITY;

    // Scenario 7 refs
    private final BlockPos s7PortAPos = new BlockPos(-40, WATER_Y, -90);
    private final BlockPos s7PortBPos = new BlockPos(40, WATER_Y, -90);
    private final BlockPos s7PortBChestPos = new BlockPos(41, WATER_Y, -90);
    private final BlockPos s7StationAPos = new BlockPos(-40, SURFACE_Y, -110);
    private final BlockPos s7StationBPos = new BlockPos(40, SURFACE_Y, -110);
    private final BlockPos s7StationBChestPos = new BlockPos(41, SURFACE_Y, -110);
    private final BlockPos s7CommStationPos = new BlockPos(-36, SURFACE_Y, -110);
    private final BlockPos s7TerminalChestPos = new BlockPos(-34, SURFACE_Y, -110);
    private static final long S7_EXPECTED_COMM_FE = 12800L;
    private long reloadedCommFe;
    private static final long S7_EXPECTED_TERMINAL_FE = 17286L;
    private UUID s7BoatTransitId;
    private UUID s7DroneTransitId;
    private UUID s7RiftId;
    private final BlockPos riftHome = new BlockPos(-36, SURFACE_Y, -106);
    private final BlockPos riftAway = new BlockPos(4608, 72, -106);

    private ServerLevel riftLevel(ServerLevel level) {
        return level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
    }
    private int s7ExpectedBoatItems = 320;
    private int s7ExpectedDroneItems = 256;

    // Scenario 9 refs: v1.2.0 Communication Base Station & Operation Terminal
    private final BlockPos s9GenPos = new BlockPos(24, SURFACE_Y, -6);
    private final BlockPos s9CablePos = new BlockPos(25, SURFACE_Y, -6);
    private final BlockPos s9CommEuPos = new BlockPos(26, SURFACE_Y, -6);
    private final BlockPos s9CommDrainPos = new BlockPos(30, SURFACE_Y, -12);
    private final BlockPos s9CommMainPos = new BlockPos(36, SURFACE_Y, -12);
    private final BlockPos s9PortAdjPos = new BlockPos(37, SURFACE_Y, -12);
    private final BlockPos s9CargoOriginAdjPos = new BlockPos(36, SURFACE_Y + 1, -12);
    private final BlockPos s9NonStationChestPos = new BlockPos(35, SURFACE_Y, -12);
    private final BlockPos s9CommSecondPos = new BlockPos(37, SURFACE_Y, -11);
    private final BlockPos s9CargoTargetPos = new BlockPos(54, SURFACE_Y, -12);
    private boolean s9DrainTick1Checked = false;
    private boolean s9DrainTick3Checked = false;
    private boolean s9DrainTick4Checked = false;
    private UUID s9RemoteDroneTransitId;

    // Scenario 8 refs: 2-Zone Isolation, Swap, Legacy Migration & Items-Before-Vehicle Regression
    private final BlockPos s8HopperPortPos = new BlockPos(-20, SURFACE_Y + 1, 0);
    private final BlockPos s8HopperTopPos = new BlockPos(-20, SURFACE_Y + 2, 0);
    private final BlockPos s8HopperBottomPos = new BlockPos(-20, SURFACE_Y, 0);
    private final BlockPos s8UpgStationPos = new BlockPos(-28, SURFACE_Y, 0);
    private final BlockPos s8UpgWestChestPos = new BlockPos(-29, SURFACE_Y, 0);
    private final BlockPos s8UpgEastChestPos = new BlockPos(-27, SURFACE_Y, 0);
    private final BlockPos s8UpgNorthChestPos = new BlockPos(-28, SURFACE_Y, -1);
    private final BlockPos s8UpgDummyTargetPos = new BlockPos(-28, SURFACE_Y, 12);

    private final BlockPos s8DroneOrigPos = new BlockPos(-20, SURFACE_Y, -16);
    private final BlockPos s8DroneTargetPos = new BlockPos(4, SURFACE_Y, -16);
    private final BlockPos s8DroneRedstonePos = new BlockPos(-21, SURFACE_Y, -16);
    private final BlockPos s8BoatWaterOrigPos = new BlockPos(-20, WATER_Y, -26);
    private final BlockPos s8BoatWaterTargetPos = new BlockPos(0, WATER_Y, -26);
    private final BlockPos s8BoatWaterRedstonePos = new BlockPos(-21, WATER_Y, -26);
    private final BlockPos s8BoatDockOrigPos = new BlockPos(-20, WATER_Y, 14);
    private final BlockPos s8BoatDockTargetPos = new BlockPos(0, WATER_Y, 14);
    private final BlockPos s8BoatDockRedstonePos = new BlockPos(-21, WATER_Y, 14);
    private UUID s8ItemsFirstDroneId;
    private UUID s8ItemsFirstBoatWaterId;
    private UUID s8ItemsFirstBoatDockId;

    TreraQaRunner(String phase) {
        this.phase = phase;
        this.qa = new TreraQaAssert(phase);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (finished || event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        if (level == null) {
            return;
        }
        // Keep headless dedicated-server Overworld from hitting vanilla's 300-tick empty-server
        // block-entity/entity pause when no players are connected (does not load any chunks).
        level.resetEmptyTime();

        try {
            step(server, level);
        } catch (Throwable error) {
            finished = true;
            TreraQaMod.LOGGER.error("[trera-qa] Unhandled QA failure in stage {}", stage, error);
            Path report = "write".equals(phase) ? WRITE_REPORT : READ_REPORT;
            Path failureTxt = Path.of("qa-" + phase + "-failure.txt");
            qa.writeFailureReport(report, failureTxt, error);
            server.halt(false);
        }
    }

    private void advance(Stage next) {
        this.stage = next;
        this.stageTicks = 0;
    }

    private void step(MinecraftServer server, ServerLevel level) throws Exception {
        stageTicks++;
        switch (stage) {
            case INIT -> {
                // Wait 2 ticks for initial world/power graph setup
                if (stageTicks < 2) {
                    return;
                }
                riftLevel(level).setChunkForced(riftAway.getX() >> 4, riftAway.getZ() >> 4, true);
                riftLevel(level).getChunk(riftAway);
                if ("write".equals(phase)) {
                    level.setDefaultSpawnPos(new BlockPos(0, -60, 0), 0.0F);
                    advance(Stage.S1_SETUP);
                } else {
                    advance(Stage.S7_READ_VERIFY_RELOADED);
                }
            }

            // =========================================================================
            // SCENARIO 1: Mod, Registry, Tag & Recipe Integrity + Real Machinera FE Flow
            // =========================================================================
            case S1_SETUP -> {
                runScenario1Setup(server, level);
                advance(Stage.S1_WAIT_EU);
            }
            case S1_WAIT_EU -> {
                if (stageTicks < 50) {
                    return;
                }
                runScenario1VerifyEuAndUpgrades(level);
                advance(Stage.S2_SETUP_AND_BATTERY_DISPATCH);
            }

            // =========================================================================
            // SCENARIO 2: Waterway Full Lifecycle (Smart Port + Electric Cargo Boat)
            // =========================================================================
            case S2_SETUP_AND_BATTERY_DISPATCH -> {
                runScenario2SetupAndBatteryDispatch(level);
                advance(Stage.S2_WAIT_BOAT_TO_B);
            }
            case S2_WAIT_BOAT_TO_B -> {
                tickScenario2WaitBoatToB(level);
            }
            case S2_INVERTER_HOLD_CHECK -> {
                if (stageTicks < 4) {
                    return;
                }
                SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(s2PortBPos);
                qa.check("s2.inverter_blocks_when_powered",
                        portB != null && portB.findDockedBoat(level) != null && !portB.tryDispatch(level, false),
                        "status=" + (portB == null ? "null" : portB.getStatusKey()));
                qa.checkEquals("s2.inverter_powered_status",
                        DispatchFailure.REDSTONE_INACTIVE.translationKey(), portB.getStatusKey());
                // Remove redstone block -> unpowered + inverter should trigger automatic dispatch!
                level.setBlock(s2PortBRedstonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                advance(Stage.S2_WAIT_INVERTER_AUTO_DISPATCH);
            }
            case S2_WAIT_INVERTER_AUTO_DISPATCH -> {
                tickScenario2WaitInverterAutoDispatch(level);
            }
            case S2_WAIT_ROUND_TRIP_RETURN -> {
                tickScenario2WaitRoundTripReturn(level);
            }

            // =========================================================================
            // SCENARIO 3: Airway Full Lifecycle (Cargo Station + Drones + RF Chips)
            // =========================================================================
            case S3_RF_AND_COST_PROBES -> {
                runScenario3RfCostProbesAndStartStdDrone(level);
                advance(Stage.S3_WAIT_STANDARD_DRONE_12);
            }
            case S3_WAIT_STANDARD_DRONE_12 -> {
                tickScenario3WaitStdDrone(level);
            }
            case S3_WAIT_HEAVY_DRONE_36 -> {
                tickScenario3WaitHeavyDrone(level);
            }
            case S3_BAYS_AND_AUTO_RETURN_START -> {
                runScenario3BaysAndAutoReturnStart(level);
                advance(Stage.S3_WAIT_BAY_DRONE_AND_RETURN_ARRIVAL);
            }
            case S3_WAIT_BAY_DRONE_AND_RETURN_ARRIVAL -> {
                tickScenario3WaitBayAndReturnArrival(level);
            }
            case S3_WAIT_UNPOWERED_HOLD -> {
                if (stageTicks < 20) {
                    return;
                }
                int waiting = LogisticsLevelManager.countWaitingReturnAt(level, s3RetBPos);
                qa.checkEquals("s3.auto_return_still_waiting_unpowered", 1, waiting);
                // Now supply target station with 1000 FE (return cost for dist=32 Standard Drone = 800 FE)
                CargoStationBlockEntity retB = (CargoStationBlockEntity) level.getBlockEntity(s3RetBPos);
                qa.check("s3.retB_present", retB != null, "retB at " + s3RetBPos);
                FeFixture.set(retB, 4000L);
                advance(Stage.S3_WAIT_TARGET_PAID_RETURN);
            }
            case S3_WAIT_TARGET_PAID_RETURN -> {
                tickScenario3WaitTargetPaidReturn(level);
            }

            // =========================================================================
            // SCENARIO 4: Unloaded-Chunk Virtual Transit (Create-Train Style)
            // =========================================================================
            case S4_SETUP_DISTANT -> {
                runScenario4SetupDistant(level);
                advance(Stage.S4_WAIT_CHUNKS_UNLOAD);
            }
            case S4_WAIT_CHUNKS_UNLOAD -> {
                tickScenario4WaitChunksUnload(level);
            }
            case S4_WAIT_UNLOADED_TRANSIT_ARRIVAL -> {
                tickScenario4WaitUnloadedArrival(level);
            }
            case S4_WAIT_TARGET_LOAD_UNLOAD -> {
                tickScenario4WaitTargetLoadAndVerify(level);
            }

            // =========================================================================
            // SCENARIO 5: Chunk Loading Upgrade (trera:chunk_loading_upgrade)
            // =========================================================================
            case S5_SETUP -> {
                runScenario5Setup(level);
                advance(Stage.S5_WAIT_HOLD_10_TICKS);
            }
            case S5_WAIT_HOLD_10_TICKS -> {
                if (stageTicks < 10) {
                    return;
                }
                runScenario5VerifyHoldAndRemove(level);
                advance(Stage.S5_WAIT_REMOVE_1_TICK);
            }
            case S5_WAIT_REMOVE_1_TICK -> {
                runScenario5VerifyRemovedAndStartDeplete(level);
                advance(Stage.S5_WAIT_DEPLETE_3_TICKS);
            }
            case S5_WAIT_DEPLETE_3_TICKS -> {
                if (stageTicks < 3) {
                    return;
                }
                CargoStationBlockEntity st = (CargoStationBlockEntity) level.getBlockEntity(s5StationPos);
                qa.check("s5.held_during_drain", st.isChunkLoaderActive()
                        && LogisticsChunkTickets.heldChunkCount(level) == 9,
                        "active=" + st.isChunkLoaderActive() + ", held=" + LogisticsChunkTickets.heldChunkCount(level));
                qa.checkClose("s5.eu_drained_to_zero", 0L, st.getStoredFe(), 1e-6);
                advance(Stage.S5_WAIT_DEPLETE_RELEASE_1_TICK);
            }
            case S5_WAIT_DEPLETE_RELEASE_1_TICK -> {
                CargoStationBlockEntity st = (CargoStationBlockEntity) level.getBlockEntity(s5StationPos);
                qa.check("s5.released_on_eu_depletion", !st.isChunkLoaderActive(),
                        "active=" + st.isChunkLoaderActive());
                qa.checkEquals("s5.held_count_zero_after_depletion", 0, LogisticsChunkTickets.heldChunkCount(level));
                ChunkPos center = new ChunkPos(s5StationPos);
                boolean anyHeld = false;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (LogisticsChunkTickets.isChunkHeld(level, new ChunkPos(center.x + dx, center.z + dz))) {
                            anyHeld = true;
                        }
                    }
                }
                qa.check("s5.all_9_tickets_released_on_depletion", !anyHeld, "anyHeld=" + anyHeld);
                advance(Stage.S6_SETUP_AND_DISPATCH);
            }

            // =========================================================================
            // SCENARIO 6: Multi-Vehicle Collision Avoidance
            // =========================================================================
            case S6_SETUP_AND_DISPATCH -> {
                runScenario6SetupAndDispatch(level);
                advance(Stage.S6_WAIT_COLLISION_COMPLETION);
            }
            case S6_WAIT_COLLISION_COMPLETION -> {
                tickScenario6WaitCompletion(level);
            }

            // =========================================================================
            // SCENARIO 8: 2-Zone Isolation, Swap, NBT Migration & Items-Before-Vehicle
            // =========================================================================
            case S8_ZONE_ISOLATION_SETUP -> {
                runScenario8ZoneIsolationSetup(level);
                advance(Stage.S8_ZONE_ISOLATION_VERIFY);
            }
            case S8_ZONE_ISOLATION_VERIFY -> {
                if (stageTicks < 35) {
                    return;
                }
                runScenario8ZoneIsolationVerify(level);
                advance(Stage.S8_ITEMS_BEFORE_VEHICLE_SETUP);
            }
            case S8_ITEMS_BEFORE_VEHICLE_SETUP -> {
                runScenario8ItemsBeforeVehicleSetup(level);
                advance(Stage.S8_ITEMS_BEFORE_VEHICLE_PLACE);
            }
            case S8_ITEMS_BEFORE_VEHICLE_PLACE -> {
                if (stageTicks < 5) {
                    return;
                }
                runScenario8ItemsBeforeVehiclePlace(level);
                advance(Stage.S8_ITEMS_BEFORE_VEHICLE_LAUNCH_CHECK);
            }
            case S8_ITEMS_BEFORE_VEHICLE_LAUNCH_CHECK -> {
                if (stageTicks < 2) {
                    return;
                }
                runScenario8ItemsBeforeVehicleLaunchCheck(level);
                advance(Stage.S8_ITEMS_BEFORE_VEHICLE_ARRIVAL);
            }
            case S8_ITEMS_BEFORE_VEHICLE_ARRIVAL -> {
                tickScenario8ItemsBeforeVehicleArrival(level);
            }

            // =========================================================================
            // SCENARIO 9: v1.2.0 Comm Base Station, Operation Terminal & Remote Menus
            // =========================================================================
            case S9_SETUP -> {
                runScenario9Setup(server, level);
                advance(Stage.S9_WAIT_DRAIN_AND_EU);
            }
            case S9_WAIT_DRAIN_AND_EU -> {
                tickScenario9DrainAndEu(level);
            }
            case S9_WAIT_REMOTE_DRONE_ARRIVAL -> {
                tickScenario9WaitRemoteDroneArrival(level);
            }

            // =========================================================================
            // SCENARIO 7: Cold-Restart / NBT Persistence (Write Phase)
            // =========================================================================
            case S7_WRITE_DISPATCH -> {
                runScenario7WriteDispatch(level);
                advance(Stage.S7_WRITE_MIDFLIGHT_SAVE_AND_HALT);
            }
            case S7_WRITE_MIDFLIGHT_SAVE_AND_HALT -> {
                if (stageTicks < 15) {
                    return;
                }
                runScenario7WriteSaveAndHalt(server, level);
            }

            // =========================================================================
            // SCENARIO 7: Cold-Restart / NBT Persistence (Read Phase)
            // =========================================================================
            case S7_READ_VERIFY_RELOADED -> {
                runScenario7ReadVerifyReloaded(level);
                advance(Stage.S7_READ_WAIT_COMPLETION);
            }
            case S7_READ_WAIT_COMPLETION -> {
                tickScenario7ReadWaitCompletion(server, level);
            }

            case DONE -> {
                finished = true;
            }
        }
    }

    // -------------------------------------------------------------------------
    // SCENARIO 1 IMPLEMENTATION
    // -------------------------------------------------------------------------

    private void runScenario1Setup(MinecraftServer server, ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 1: Mod, Registry, Tags, Recipes & Machinera Power ===");
        qa.check("s1.mod_mhera_loaded", ModList.get().isLoaded("mhera"), "mhera loaded");
        qa.check("s1.mod_trera_loaded", ModList.get().isLoaded("trera"), "trera loaded");

        // Flat world sanity check
        qa.check("s1.flat_world_bedrock",
                level.getBlockState(new BlockPos(0, -64, 0)).is(Blocks.BEDROCK)
                        && level.getBlockState(new BlockPos(0, SURFACE_Y, 0)).isAir(),
                "bedrock@-64=" + level.getBlockState(new BlockPos(0, -64, 0)) + ", air@-58=" + level.getBlockState(new BlockPos(0, SURFACE_Y, 0)));

        // 4 blocks
        for (String id : List.of("smart_port", "cargo_station", "energy_station", "comm_base_station")) {
            ResourceLocation rl = TreraCoords.id(id);
            qa.check("s1.block." + id, ForgeRegistries.BLOCKS.containsKey(rl), rl.toString());
            qa.check("s1.be." + id, ForgeRegistries.BLOCK_ENTITY_TYPES.containsKey(rl), rl.toString());
        }
        // 2 entities
        for (String id : List.of("electric_cargo_boat", "cargo_drone")) {
            ResourceLocation rl = TreraCoords.id(id);
            qa.check("s1.entity." + id, ForgeRegistries.ENTITY_TYPES.containsKey(rl), rl.toString());
        }
        // 14 items + 14 live crafting recipes
        List<String> allItems = List.of(
                "smart_port", "cargo_station", "energy_station", "comm_base_station", "operation_terminal",
                "electric_cargo_boat", "transport_drone", "heavy_transport_drone",
                "rf_chip_1", "rf_chip_2", "rf_chip_3", "chunk_loading_upgrade",
                "dimension_rift_upgrade", "signal_amplifier_upgrade"
        );
        for (String id : allItems) {
            ResourceLocation rl = TreraCoords.id(id);
            qa.check("s1.item." + id, ForgeRegistries.ITEMS.containsKey(rl), rl.toString());
            Optional<? extends Recipe<?>> recipeOpt = server.getRecipeManager().byKey(rl);
            qa.check("s1.recipe_exists." + id, recipeOpt.isPresent(), "recipe " + rl);
            Recipe<?> recipe = recipeOpt.get();
            ItemStack result = QaForgeCompat.recipeResult(recipe, server);
            Item expectedItem = ForgeRegistries.ITEMS.getValue(rl);
            qa.check("s1.recipe_output." + id,
                    !result.isEmpty() && result.getItem() == expectedItem,
                    "result=" + result);
            int nonEmptyIngs = 0;
            for (Ingredient ing : recipe.getIngredients()) {
                if (!ing.isEmpty()) {
                    nonEmptyIngs++;
                    qa.check("s1.recipe_ing_valid." + id + "." + nonEmptyIngs,
                            ing.getItems().length > 0,
                            "ingredient resolved items=" + ing.getItems().length);
                }
            }
            qa.check("s1.recipe_has_ingredients." + id, nonEmptyIngs > 0, "nonEmptyIngs=" + nonEmptyIngs);
        }
        // 4 menus
        for (String id : List.of("smart_port", "cargo_station", "energy_station", "electric_cargo_boat")) {
            ResourceLocation rl = TreraCoords.id(id);
            qa.check("s1.menu." + id, ForgeRegistries.MENU_TYPES.containsKey(rl), rl.toString());
        }

        // Common relocation protection tag, Transitera grouping tags, recipe common tags, and SmartPort rotate/mirror
        for (String id : List.of("smart_port", "cargo_station", "energy_station", "comm_base_station")) {
            ResourceLocation rl = TreraCoords.id(id);
            BlockState defaultState = ForgeRegistries.BLOCKS.getValue(rl).defaultBlockState();
            ItemStack itemStack = new ItemStack(ForgeRegistries.ITEMS.getValue(rl));
            qa.check("s1.tag.relocation_not_supported." + id,
                    defaultState.is(TreraCoords.TAG_FORGE_RELOCATION_NOT_SUPPORTED), rl.toString());
            qa.check("s1.tag.power_blocks.block." + id,
                    defaultState.is(TreraCoords.blockTag("trera", "power_blocks")), rl.toString());
            qa.check("s1.tag.power_blocks.item." + id,
                    itemStack.is(TreraCoords.itemTag("trera", "power_blocks")), rl.toString());
        }
        for (String id : List.of("smart_port", "cargo_station", "energy_station")) {
            ResourceLocation rl = TreraCoords.id(id);
            qa.check("s1.tag.stations.block." + id,
                    ForgeRegistries.BLOCKS.getValue(rl).defaultBlockState().is(TreraCoords.blockTag("trera", "stations")),
                    rl.toString());
            qa.check("s1.tag.stations.item." + id,
                    new ItemStack(ForgeRegistries.ITEMS.getValue(rl)).is(TreraCoords.itemTag("trera", "stations")),
                    rl.toString());
        }
        for (String id : List.of("rf_chip_1", "rf_chip_2", "rf_chip_3")) {
            ResourceLocation rl = TreraCoords.id(id);
            qa.check("s1.tag.rf_chips." + id,
                    new ItemStack(ForgeRegistries.ITEMS.getValue(rl)).is(TreraCoords.itemTag("trera", "rf_chips")),
                    rl.toString());
        }
        for (String id : List.of("transport_drone", "heavy_transport_drone")) {
            ResourceLocation rl = TreraCoords.id(id);
            qa.check("s1.tag.drones." + id,
                    new ItemStack(ForgeRegistries.ITEMS.getValue(rl)).is(TreraCoords.itemTag("trera", "drones")),
                    rl.toString());
        }
        ItemStack singleUseBat = TreraQaHelpers.itemStack(LogisticsConstants.SINGLE_USE_BATTERY_ID, 1);
        qa.check("s1.tag.single_use_batteries",
                singleUseBat.is(TreraCoords.TAG_SINGLE_USE_BATTERIES) && TreraCoords.isSingleUseBattery(singleUseBat),
                "mhera:single_use_battery");
        qa.check("s1.tag.common_recipe_inputs",
                new ItemStack(Items.CHEST).is(TreraCoords.itemTag("forge", "chests/wooden"))
                        && new ItemStack(Items.REDSTONE).is(TreraCoords.itemTag("forge", "dusts/redstone"))
                        && new ItemStack(Items.ENDER_PEARL).is(TreraCoords.itemTag("forge", "ender_pearls"))
                        && new ItemStack(Items.BLUE_STAINED_GLASS_PANE).is(TreraCoords.itemTag("forge", "glass_panes"))
                        && TreraQaHelpers.itemStack("mhera:iron_plate", 1).is(TreraCoords.itemTag("forge", "plates/iron"))
                        && TreraQaHelpers.itemStack("mhera:steel_plate", 1).is(TreraCoords.itemTag("forge", "plates/steel"))
                        && TreraQaHelpers.itemStack("mhera:copper_plate", 1).is(TreraCoords.itemTag("forge", "plates/copper"))
                        && TreraQaHelpers.itemStack("mhera:gold_plate", 1).is(TreraCoords.itemTag("forge", "plates/gold"))
                        && TreraQaHelpers.itemStack("mhera:circuit", 1).is(TreraCoords.itemTag("forge", "circuits/basic"))
                        && TreraQaHelpers.itemStack("mhera:advanced_circuit", 1).is(TreraCoords.itemTag("forge", "circuits/advanced")),
                "forge common recipe tags populated");

        BlockState spNorth = TreraRegistries.SMART_PORT_BLOCK.get().defaultBlockState()
                .setValue(SmartPortBlock.FACING, Direction.NORTH);
        qa.check("s1.block.smart_port_rotate_and_mirror",
                spNorth.rotate(Rotation.CLOCKWISE_90).getValue(SmartPortBlock.FACING) == Direction.EAST
                        && spNorth.mirror(Mirror.LEFT_RIGHT).getValue(SmartPortBlock.FACING) == Direction.SOUTH,
                "rotate+mirror");
        qa.check("s1.wrench.mhera_wrench_excluded",
                !TreraCoords.isThirdPartyWrench(TreraQaHelpers.itemStack("mhera:wrench", 1))
                        && !TreraCoords.isThirdPartyWrench(TreraQaHelpers.itemStack("mhera:electric_wrench", 1)),
                "mhera wrenches excluded");

        // Place Machinera Generator + 2 insulated_copper_cable + Smart Port & Cargo Station
        Block cableBlock = TreraQaHelpers.requireBlock("mhera:insulated_copper_cable");
        Block genBlock = TreraQaHelpers.requireBlock("mhera:generator");
        // Stone floor underneath
        for (int x = 7; x <= 13; x++) {
            level.setBlock(new BlockPos(x, SURFACE_Y - 1, 0), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        // Place cables with ALL 6 arm properties explicitly FALSE first so ONLY real neighbor updates
        // through CableBlock.updateShape -> CableBlock.connects (via #mhera:cable_connectable tag) flip arms to TRUE!
        BlockState disconnectedCable = TreraQaHelpers.withAllCableArmsFalse(cableBlock.defaultBlockState());
        level.setBlock(s1CablePortPos, disconnectedCable, Block.UPDATE_ALL);
        level.setBlock(s1CableStationPos, disconnectedCable, Block.UPDATE_ALL);
        level.setBlock(s1GenPos, genBlock.defaultBlockState(), Block.UPDATE_ALL);
        SmartPortBlockEntity port = TreraQaHelpers.placeSmartPort(level, s1PortPos, Direction.SOUTH, "S1-PowerPort");
        CargoStationBlockEntity station = TreraQaHelpers.placeCargoStation(level, s1StationPos, "S1-PowerStation");

        // Verify #mhera:cable_connectable visual arm connection properties on BOTH cables (and disconnected air faces stay false)!
        BlockState cablePortState = level.getBlockState(s1CablePortPos);
        BlockState cableStationState = level.getBlockState(s1CableStationPos);
        Boolean portArm = TreraQaHelpers.getCableDirectionProp(cablePortState, Direction.EAST);
        Boolean portAirArm = TreraQaHelpers.getCableDirectionProp(cablePortState, Direction.NORTH);
        Boolean stationArm = TreraQaHelpers.getCableDirectionProp(cableStationState, Direction.WEST);
        Boolean stationAirArm = TreraQaHelpers.getCableDirectionProp(cableStationState, Direction.NORTH);
        Boolean genArmEast = TreraQaHelpers.getCableDirectionProp(cablePortState, Direction.WEST);
        Boolean genArmWest = TreraQaHelpers.getCableDirectionProp(cableStationState, Direction.EAST);
        qa.check("s1.tag_cable_connects_smart_port",
                Boolean.TRUE.equals(portArm) && Boolean.FALSE.equals(portAirArm),
                "cable@11 east=" + portArm + ", north=" + portAirArm + ", state=" + cablePortState);
        qa.check("s1.tag_cable_connects_cargo_station",
                Boolean.TRUE.equals(stationArm) && Boolean.FALSE.equals(stationAirArm),
                "cable@9 west=" + stationArm + ", north=" + stationAirArm + ", state=" + cableStationState);
        qa.check("s1.cable_connects_generator", Boolean.TRUE.equals(genArmEast) && Boolean.TRUE.equals(genArmWest),
                "cable@11 west=" + genArmEast + ", cable@9 east=" + genArmWest);

        // Verify base capacity = 14400 FE & base inputLimit() = 128 FE/t
        qa.checkClose("s1.port_base_capacity", 57600L, port.maxCapacityFe(), 1e-6);
        qa.checkClose("s1.port_base_packet_limit", 128L, port.getEvaluatedUpgrades().inputFePerTick(), 1e-6);
        qa.checkClose("s1.station_base_capacity", 57600L, station.maxCapacityFe(), 1e-6);
        qa.checkClose("s1.station_base_packet_limit", 128L, station.getEvaluatedUpgrades().inputFePerTick(), 1e-6);

        // Fuel the Machinera Generator with coal
        boolean fueled = TreraQaHelpers.insertItemIntoBlock(level, s1GenPos, new ItemStack(Items.COAL, 16));
        qa.check("s1.mhera_generator_fueled", fueled, "inserted 16 coal into mhera:generator");
    }

    private void runScenario1VerifyEuAndUpgrades(ServerLevel level) {
        SmartPortBlockEntity port = (SmartPortBlockEntity) level.getBlockEntity(s1PortPos);
        CargoStationBlockEntity station = (CargoStationBlockEntity) level.getBlockEntity(s1StationPos);
        qa.check("s1.port_received_real_mhera_eu", port != null && port.getStoredFe() > 0L,
                "port.storedFe=" + (port == null ? "null" : port.getStoredFe()));
        qa.check("s1.station_received_real_mhera_eu", station != null && station.getStoredFe() > 0L,
                "station.storedFe=" + (station == null ? "null" : station.getStoredFe()));
        qa.metric("s1.port_eu_after_50t", port.getStoredFe());
        qa.metric("s1.station_eu_after_50t", station.getStoredFe());

        // Verify mhera:energy_storage_upgrade -> 24400 FE & mhera:transformer_upgrade -> 128 FE/t
        port.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:energy_storage_upgrade", 1));
        port.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START + 1, TreraQaHelpers.itemStack("mhera:transformer_upgrade", 1));
        qa.checkClose("s1.port_upgraded_capacity", 97600L, port.maxCapacityFe(), 1e-6);
        qa.checkClose("s1.port_upgraded_packet_limit", 512L, port.getEvaluatedUpgrades().inputFePerTick(), 1e-6);

        station.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:energy_storage_upgrade", 1));
        station.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START + 1, TreraQaHelpers.itemStack("mhera:transformer_upgrade", 1));
        qa.checkClose("s1.station_upgraded_capacity", 97600L, station.maxCapacityFe(), 1e-6);
        qa.checkClose("s1.station_upgraded_packet_limit", 512L, station.getEvaluatedUpgrades().inputFePerTick(), 1e-6);
    }

    // -------------------------------------------------------------------------
    // SCENARIO 2 IMPLEMENTATION
    // -------------------------------------------------------------------------

    private void runScenario2SetupAndBatteryDispatch(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 2: Waterway Full Lifecycle ===");
        TreraQaHelpers.buildCanalEastWest(level, 1, 37, WATER_Y, 30);

        SmartPortBlockEntity portA = TreraQaHelpers.placeSmartPort(level, s2PortAPos, Direction.EAST, "S2-PortA");
        SmartPortBlockEntity portB = TreraQaHelpers.placeSmartPort(level, s2PortBPos, Direction.WEST, "S2-PortB");
        qa.check("s2.portA_berth_detected", portA.getWaterBerthPos() != null, "berthA=" + portA.getWaterBerthPos());
        qa.check("s2.portB_berth_detected", portB.getWaterBerthPos() != null, "berthB=" + portB.getWaterBerthPos());

        // Place Chest + Shulker Box + Machinera Iron Storage Box adjacent to Port A AND Port B
        Block ironStorageBox = TreraQaHelpers.requireBlock("mhera:iron_storage_box");
        level.setBlock(s2PortAContainers.get(0), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s2PortAContainers.get(1), Blocks.SHULKER_BOX.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s2PortAContainers.get(2), ironStorageBox.defaultBlockState(), Block.UPDATE_ALL);

        level.setBlock(s2PortBContainers.get(0), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s2PortBContainers.get(1), Blocks.SHULKER_BOX.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s2PortBContainers.get(2), ironStorageBox.defaultBlockState(), Block.UPDATE_ALL);

        // Load 42 distinct item stacks (> 27 slots!) across Chest (16), Shulker Box (13), Iron Storage Box (13)
        List<ItemStack> all42 = TreraQaHelpers.distinctStacks(42, 16);
        s2ExpectedCargo = new HashMap<>();
        for (int i = 0; i < 42; i++) {
            ItemStack st = all42.get(i);
            BlockPos dest = i < 16 ? s2PortAContainers.get(0)
                    : (i < 29 ? s2PortAContainers.get(1) : s2PortAContainers.get(2));
            boolean ok = TreraQaHelpers.insertItemIntoBlock(level, dest, st);
            qa.check("s2.seed_cargo_" + i, ok, "inserted " + st + " into " + dest);
            s2ExpectedCargo.merge(st.getItem(), st.getCount(), Integer::sum);
        }

        // Spawn and dock boat at Port A
        ElectricCargoBoatEntity boat = TreraQaHelpers.spawnDockedBoatAt(level, portA);
        qa.check("s2.boat_docked_at_portA", portA.findDockedBoat(level) == boat, "docked boat found");

        // Configure Port A -> Port B (install pulling_upgrade on Port A & ejector_upgrade on Port B
        // to exercise 42-stack multi-container adjacent I/O under strict 2-zone rules)
        portA.setTargetPos(s2PortBPos);
        portA.setAutoReturn(false);
        FeFixture.set(portA, 40000L);
        portA.setEnergyPriority(EnergyPriority.BATTERY_FIRST);
        portA.setItem(SmartPortBlockEntity.SLOT_BATTERY, TreraQaHelpers.itemStack("mhera:single_use_battery", 4));
        portA.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:pulling_upgrade", 1));
        portB.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START + 1, TreraQaHelpers.itemStack("mhera:ejector_upgrade", 1));

        // 0) GUI sync MUST report water connected BEFORE any dispatch ever runs (regression check!)
        var initialSync = portA.buildSyncPacket(level);
        qa.check("s2.gui.water_connected_before_first_dispatch",
                initialSync.hasWaterBerth() && initialSync.targetWaterConnected(),
                "hasBerth=" + initialSync.hasWaterBerth() + ", waterConnected=" + initialSync.targetWaterConnected());

        // Switching to a dry/disconnected Smart Port MUST immediately report disconnected (never inherit true!)
        BlockPos dryPortPos = s2PortAPos.offset(0, 0, -6);
        TreraQaHelpers.placeSmartPort(level, dryPortPos, Direction.NORTH, "S2-DryPort");
        portA.setTargetPos(dryPortPos);
        var drySync = portA.buildSyncPacket(level);
        qa.check("s2.gui.target_switch_dry_port_disconnected",
                !drySync.targetWaterConnected(),
                "dryWaterConnected=" + drySync.targetWaterConnected());
        level.setBlock(dryPortPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        portA.setTargetPos(s2PortBPos);

        // 1) Build stone dam -> GUI sync MUST detect blockage on reopen AND dispatch MUST fail with WATER_DISCONNECTED
        TreraQaHelpers.setEastWestDam(level, 19, WATER_Y, 30, true);
        portA.requestImmediateWaterCheck();
        var damSync = portA.buildSyncPacket(level);
        qa.check("s2.gui.dam_flips_sync_disconnected_without_dispatch",
                !damSync.targetWaterConnected(),
                "damWaterConnected=" + damSync.targetWaterConnected());

        boolean damDispatched = portA.tryDispatch(level, true);
        qa.check("s2.stone_dam_blocks_dispatch", !damDispatched, "damDispatched=" + damDispatched);
        qa.checkEquals("s2.stone_dam_failure_reason",
                DispatchFailure.WATER_DISCONNECTED.translationKey(), portA.getStatusKey());

        // 2) Open canal -> GUI reopen MUST immediately flip back to connected AND clear stale WATER_DISCONNECTED status
        TreraQaHelpers.setEastWestDam(level, 19, WATER_Y, 30, false);
        portA.requestImmediateWaterCheck();
        var reopenedSync = portA.buildSyncPacket(level);
        qa.check("s2.gui.reopened_canal_sync_connected_before_dispatch",
                reopenedSync.targetWaterConnected() && "status.trera.ready".equals(reopenedSync.statusKey()),
                "reopenedWaterConnected=" + reopenedSync.targetWaterConnected() + ", status=" + reopenedSync.statusKey());

        // BATTERY_FIRST dispatch consumes 2 single-use batteries, FE untouched!
        boolean dispatched = portA.tryDispatch(level, true);
        qa.check("s2.battery_first_dispatch_ok", dispatched, "status=" + portA.getStatusKey());
        qa.checkEquals("s2.battery_first_consumed_2", 2, portA.getBatteryCount());
        qa.checkClose("s2.battery_first_eu_untouched", 40000L, portA.getStoredFe(), 1e-6);

        s2BoatTransitId = boat.getTransitId();
        qa.check("s2.boat_bound_to_transit", s2BoatTransitId != null, "transitId=" + s2BoatTransitId);
        qa.check("s2.boat_is_autonomous_transit", boat.isAutonomousTransit(), "isAutonomousTransit=true");
        qa.checkEquals("s2.boat_loaded_42_stacks", 42,
                LogisticsSavedData.get(level).getTransitCargo(s2BoatTransitId).size());

        // Check active-transit riding block immediately!
        Villager intruder = EntityType.VILLAGER.create(level);
        intruder.setPos(boat.getX(), boat.getY(), boat.getZ());
        level.addFreshEntity(intruder);
        boolean intruderBoarded = intruder.startRiding(boat);
        qa.check("s2.riding_blocked_canAddPassenger", !intruderBoarded && boat.getPassengers().isEmpty(),
                "intruderBoarded=" + intruderBoarded + ", passengers=" + boat.getPassengers().size());
        FakePlayer fakePlayer = FakePlayerFactory.getMinecraft(level);
        fakePlayer.setPos(boat.getX(), boat.getY(), boat.getZ());
        boat.interact(fakePlayer, InteractionHand.MAIN_HAND);
        qa.check("s2.riding_blocked_interact", boat.getPassengers().isEmpty(),
                "passengers after interact=" + boat.getPassengers().size());
        intruder.discard();
        s2RidingBlockedChecked = true;
    }

    private void tickScenario2WaitBoatToB(ServerLevel level) {
        if (stageTicks > 400) {
            throw new AssertionError("Scenario 2 boat A->B timed out after 400 ticks");
        }
        if (LogisticsLevelManager.isTransitActive(level, s2BoatTransitId)) {
            return;
        }
        qa.check("s2.riding_blocked_verified", s2RidingBlockedChecked, "verified during active transit");
        // Boat arrived at Port B! Verify all 42 distinct stacks (672 items) unloaded into Port B's containers with 0 lost items!
        Map<Item, Integer> delivered = TreraQaHelpers.countItemsInBlocks(level, s2PortBContainers);
        qa.checkEquals("s2.delivered_total_items", 42 * 16, TreraQaHelpers.totalItemCount(delivered));
        qa.checkEquals("s2.delivered_distinct_stacks", 42, delivered.size());
        qa.check("s2.delivered_exact_cargo_match", delivered.equals(s2ExpectedCargo),
                "matched 42 distinct item types across Chest + Shulker Box + Machinera Iron Storage Box");

        // Confirm items spilled across >1 container (since 42 stacks > 27-slot single container),
        // exercising both Shulker Box (NORTH) and Machinera Iron Storage Box (SOUTH) on unload!
        int chestItems = TreraQaHelpers.totalItemCount(TreraQaHelpers.countItemsInBlocks(level, List.of(s2PortBContainers.get(0))));
        int shulkerItems = TreraQaHelpers.totalItemCount(TreraQaHelpers.countItemsInBlocks(level, List.of(s2PortBContainers.get(1))));
        int ironBoxItems = TreraQaHelpers.totalItemCount(TreraQaHelpers.countItemsInBlocks(level, List.of(s2PortBContainers.get(2))));
        int nonEmptyContainers = (chestItems > 0 ? 1 : 0) + (shulkerItems > 0 ? 1 : 0) + (ironBoxItems > 0 ? 1 : 0);
        qa.check("s2.multi_container_unload_gt27", nonEmptyContainers >= 2 && shulkerItems > 0 && ironBoxItems > 0,
                "chest=" + chestItems + ", shulker=" + shulkerItems + ", ironStorageBox=" + ironBoxItems);

        SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(s2PortBPos);
        ElectricCargoBoatEntity dockedBoat = portB.findDockedBoat(level);
        qa.check("s2.boat_docked_at_portB", dockedBoat != null && !dockedBoat.isAutonomousTransit(),
                "dockedBoat=" + dockedBoat);
        qa.checkEquals("s2.boat_hold_empty_after_unload", 0, dockedBoat.snapshotCargoList().size());

        // Clear Port B containers so return leg doesn't reload them
        for (BlockPos cp : s2PortBContainers) {
            TreraQaHelpers.clearContainerBlock(level, cp);
        }

        // Now test FE_FIRST + autoReturn=true: 3000 FE fails, 6000 FE succeeds + redstone + inverter + pre-launch rider!
        portB.setTargetPos(s2PortAPos);
        portB.setAutoReturn(true);
        portB.setEnergyPriority(EnergyPriority.FE_FIRST);
        portB.setItem(SmartPortBlockEntity.SLOT_BATTERY, ItemStack.EMPTY);
        FeFixture.set(portB, 12000L);

        boolean fail3000 = portB.tryDispatch(level, true);
        qa.check("s2.roundtrip_3000eu_fails", !fail3000, "fail3000=" + fail3000);
        qa.checkEquals("s2.roundtrip_3000eu_reason",
                DispatchFailure.INSUFFICIENT_ENERGY.translationKey(), portB.getStatusKey());

        // Supply 7000 FE (enough for 6000 FE round-trip)
        FeFixture.set(portB, 28000L);

        // Verify normal redstone (no inverter, unpowered -> REDSTONE_INACTIVE)
        boolean unpoweredFail = portB.tryDispatch(level, false);
        qa.check("s2.normal_redstone_unpowered_blocked", !unpoweredFail, "unpoweredFail=" + unpoweredFail);
        qa.checkEquals("s2.normal_redstone_unpowered_reason",
                DispatchFailure.REDSTONE_INACTIVE.translationKey(), portB.getStatusKey());

        // Seat a pre-launch passenger BEFORE launch while boat is docked & idle!
        s2PreLaunchRider = EntityType.VILLAGER.create(level);
        s2PreLaunchRider.setPos(dockedBoat.getX(), dockedBoat.getY(), dockedBoat.getZ());
        level.addFreshEntity(s2PreLaunchRider);
        boolean preSeated = s2PreLaunchRider.startRiding(dockedBoat);
        qa.check("s2.prelaunch_passenger_boarded", preSeated && dockedBoat.getPassengers().contains(s2PreLaunchRider),
                "preSeated=" + preSeated);

        // Install mhera:redstone_inverter_upgrade BEFORE placing redstone block so neighborChanged does not dispatch on rising edge!
        portB.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:redstone_inverter_upgrade", 1));
        level.setBlock(s2PortBRedstonePos, Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        advance(Stage.S2_INVERTER_HOLD_CHECK);
    }

    private void tickScenario2WaitInverterAutoDispatch(ServerLevel level) {
        if (stageTicks > 25) {
            throw new AssertionError("Scenario 2 inverted redstone auto-dispatch did not trigger within 25 ticks");
        }
        SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(s2PortBPos);
        // Look for an active boat transit originating from Port B
        BlockPos3i portBCore = TreraCoords.toCore(s2PortBPos);
        for (TransitRecord rec : LogisticsLevelManager.activeTransits(level)) {
            if (rec.vehicleKind().isBoat() && rec.originPos().equals(portBCore)) {
                s2ReturnBoatTransitId = rec.id();
                break;
            }
        }
        if (s2ReturnBoatTransitId == null) {
            return;
        }
        // Remove inverter upgrade now so Port B won't immediately re-dispatch after auto-return docks!
        portB.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START, ItemStack.EMPTY);

        qa.check("s2.inverter_auto_dispatched_unpowered", true, "transitId=" + s2ReturnBoatTransitId);
        qa.checkClose("s2.roundtrip_consumed_6000eu", 4000L, portB.getStoredFe(), 1e-6);

        // Verify pre-launch passenger STILL seated right after launch!
        ElectricCargoBoatEntity liveBoat = findBoatByTransit(level, s2ReturnBoatTransitId);
        qa.check("s2.prelaunch_rider_stays_seated_at_launch",
                liveBoat != null && liveBoat.isAutonomousTransit()
                        && liveBoat.getPassengers().contains(s2PreLaunchRider)
                        && liveBoat.getControllingPassenger() == null,
                "boat=" + liveBoat + ", passengers=" + (liveBoat == null ? "null" : liveBoat.getPassengers().size()));
        advance(Stage.S2_WAIT_ROUND_TRIP_RETURN);
    }

    private void tickScenario2WaitRoundTripReturn(ServerLevel level) {
        if (stageTicks > 650) {
            throw new AssertionError("Scenario 2 boat round-trip timed out after 650 ticks");
        }
        if (LogisticsLevelManager.isTransitActive(level, s2ReturnBoatTransitId)) {
            if (!s2PreLaunchRiderMidChecked && stageTicks == 15) {
                ElectricCargoBoatEntity liveBoat = findBoatByTransit(level, s2ReturnBoatTransitId);
                qa.check("s2.prelaunch_rider_stays_seated_mid_transit",
                        liveBoat != null && liveBoat.isAutonomousTransit()
                                && liveBoat.getPassengers().contains(s2PreLaunchRider)
                                && s2PreLaunchRider.getVehicle() == liveBoat,
                        "mid-transit rider vehicle=" + s2PreLaunchRider.getVehicle());
                s2PreLaunchRiderMidChecked = true;
            }
            return;
        }
        qa.check("s2.prelaunch_rider_mid_check_ran", s2PreLaunchRiderMidChecked, "mid-transit rider check ran");
        SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(s2PortBPos);
        ElectricCargoBoatEntity returnedBoat = portB.findDockedBoat(level);
        qa.check("s2.auto_return_boat_docked_back_at_origin",
                returnedBoat != null && !returnedBoat.isAutonomousTransit(),
                "returnedBoat=" + returnedBoat);
        if (s2PreLaunchRider != null && !s2PreLaunchRider.isRemoved()) {
            s2PreLaunchRider.stopRiding();
            s2PreLaunchRider.discard();
        }
        advance(Stage.S3_RF_AND_COST_PROBES);
    }

    // -------------------------------------------------------------------------
    // SCENARIO 3 IMPLEMENTATION
    // -------------------------------------------------------------------------

    private void runScenario3RfCostProbesAndStartStdDrone(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 3: Airway Full Lifecycle ===");
        BlockPos rfOrigPos = new BlockPos(-100, SURFACE_Y, 60);
        BlockPos rf300Pos = new BlockPos(50, SURFACE_Y, -90);     // Manhattan dist = 150 + 150 = 300
        BlockPos rf600Pos = new BlockPos(200, SURFACE_Y, -240);   // Manhattan dist = 300 + 300 = 600

        CargoStationBlockEntity rfOrig = TreraQaHelpers.placeCargoStation(level, rfOrigPos, "S3-RfOrig");
        TreraQaHelpers.placeCargoStation(level, rf300Pos, "S3-Rf300");
        TreraQaHelpers.placeCargoStation(level, rf600Pos, "S3-Rf600");

        // 1) Missing RF chip -> NO_RF_CHIP
        rfOrig.setTargetPos(rf300Pos);
        rfOrig.setAutoReturn(false);
        FeFixture.set(rfOrig, 57600L);
        rfOrig.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        qa.check("s3.no_rf_chip_blocked", !rfOrig.tryDispatch(level, true), "status=" + rfOrig.getStatusKey());
        qa.checkEquals("s3.no_rf_chip_reason", DispatchFailure.NO_RF_CHIP.translationKey(), rfOrig.getStatusKey());

        // 2) rf_chip_1 (256m) rejects distance 300 -> OUT_OF_RF_RANGE
        rfOrig.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        qa.checkEquals("s3.rf_chip_1_tier", RfChipTier.TIER_1, rfOrig.getRfChipTier());
        qa.check("s3.rf_chip_1_rejects_300", !rfOrig.tryDispatch(level, true), "status=" + rfOrig.getStatusKey());
        qa.checkEquals("s3.rf_chip_1_rejects_300_reason", DispatchFailure.OUT_OF_RF_RANGE.translationKey(), rfOrig.getStatusKey());

        // 3) rf_chip_2 (512m) accepts distance 300: 2000/4000 FE and 2/4 batteries
        rfOrig.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_2", 1));
        TransiteraApi.vehicles().register(VehicleSpec.builder("qa:hauler", "minecraft:wooden_hoe",
                "trera:cargo_station").airborne(true).baseSpeed(1.37).cargoSlots(24).energyMultiplier(3).build());
        try {
            probeDroneCost(level, rfOrig, rf300Pos, "minecraft:wooden_hoe", EnergyPriority.FE_FIRST,
                    40000L, 0, 24000L, 0, "s3.addon");
        } finally {
            TransiteraApi.vehicles().unregister("qa:hauler");
        }
        probeDroneCost(level, rfOrig, rf300Pos, "trera:transport_drone", EnergyPriority.FE_FIRST, 40000L, 0, 8000L, 0, "s3.rf2_300_std_eu");
        probeDroneCost(level, rfOrig, rf300Pos, "trera:heavy_transport_drone", EnergyPriority.FE_FIRST, 40000L, 0, 16000L, 0, "s3.rf2_300_heavy_eu");
        probeDroneCost(level, rfOrig, rf300Pos, "trera:transport_drone", EnergyPriority.BATTERY_FIRST, 40000L, 10, 0L, 2, "s3.rf2_300_std_bat");
        probeDroneCost(level, rfOrig, rf300Pos, "trera:heavy_transport_drone", EnergyPriority.BATTERY_FIRST, 40000L, 10, 0L, 4, "s3.rf2_300_heavy_bat");

        // 4) rf_chip_2 rejects distance 600 -> OUT_OF_RF_RANGE
        rfOrig.setTargetPos(rf600Pos);
        FeFixture.set(rfOrig, 57600L);
        rfOrig.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        qa.check("s3.rf_chip_2_rejects_600", !rfOrig.tryDispatch(level, true), "status=" + rfOrig.getStatusKey());
        qa.checkEquals("s3.rf_chip_2_rejects_600_reason", DispatchFailure.OUT_OF_RF_RANGE.translationKey(), rfOrig.getStatusKey());

        // 5) rf_chip_3 (1024m) accepts distance 600: 7000/14000 FE and 5/10 batteries
        rfOrig.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_3", 1));
        probeDroneCost(level, rfOrig, rf600Pos, "trera:transport_drone", EnergyPriority.FE_FIRST, 57600L, 0, 28000L, 0, "s3.rf3_600_std_eu");
        probeDroneCost(level, rfOrig, rf600Pos, "trera:heavy_transport_drone", EnergyPriority.FE_FIRST, 57600L, 0, 56000L, 0, "s3.rf3_600_heavy_eu");
        probeDroneCost(level, rfOrig, rf600Pos, "trera:transport_drone", EnergyPriority.BATTERY_FIRST, 57600L, 16, 0L, 5, "s3.rf3_600_std_bat");
        probeDroneCost(level, rfOrig, rf600Pos, "trera:heavy_transport_drone", EnergyPriority.BATTERY_FIRST, 57600L, 16, 0L, 10, "s3.rf3_600_heavy_bat");

        // 6) Standard Drone (12 stacks, faster 0.80) vs Heavy Drone (36 stacks, slower 0.50)
        CargoStationBlockEntity cargoA = TreraQaHelpers.placeCargoStation(level, s3CargoAPos, "S3-CargoA");
        CargoStationBlockEntity cargoB = TreraQaHelpers.placeCargoStation(level, s3CargoBPos, "S3-CargoB");
        level.setBlock(s3CargoAContainers.get(0), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s3CargoAContainers.get(1), Blocks.SHULKER_BOX.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s3CargoBContainers.get(0), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s3CargoBContainers.get(1), Blocks.SHULKER_BOX.defaultBlockState(), Block.UPDATE_ALL);

        // Seed 40 distinct stacks (x8 = 320 items) adjacent to CargoA
        List<ItemStack> stacks40 = TreraQaHelpers.distinctStacks(40, 8);
        for (int i = 0; i < 40; i++) {
            BlockPos dest = i < 20 ? s3CargoAContainers.get(0) : s3CargoAContainers.get(1);
            qa.check("s3.std_seed_" + i, TreraQaHelpers.insertItemIntoBlock(level, dest, stacks40.get(i)), "seed");
        }

        cargoA.setTargetPos(s3CargoBPos);
        cargoA.setAutoReturn(false);
        cargoA.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        cargoA.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        cargoA.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:pulling_upgrade", 1));
        FeFixture.set(cargoA, 20000L);
        cargoB.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:ejector_upgrade", 1));

        qa.check("s3.std_drone_dispatch_ok", cargoA.tryDispatch(level, true), "status=" + cargoA.getStatusKey());
        TransitRecord stdRec = findLatestTransitFrom(level, s3CargoAPos, VehicleKind.STANDARD_DRONE);
        qa.check("s3.std_drone_record_found", stdRec != null, "stdRec=" + stdRec);
        s3StdDroneTransitId = stdRec.id();
        qa.checkClose("s3.std_drone_speed_080", 0.80, stdRec.baseSpeed(), 1e-6);
        List<ItemStack> stdCargo = LogisticsLevelManager.data(level).getTransitCargo(s3StdDroneTransitId);
        qa.checkEquals("s3.std_drone_max_12_stacks", 12, stdCargo.size());
    }

    private void probeDroneCost(
            ServerLevel level,
            CargoStationBlockEntity station,
            BlockPos targetPos,
            String droneItemId,
            EnergyPriority priority,
            double startEu,
            int startBats,
            double expectedEuSpent,
            int expectedBatsSpent,
            String keyPrefix
    ) {
        station.setTargetPos(targetPos);
        station.setAutoReturn(false);
        station.setEnergyPriority(priority);
        FeFixture.set(station, startEu);
        station.setItem(CargoStationBlockEntity.SLOT_BATTERY,
                startBats > 0 ? TreraQaHelpers.itemStack("mhera:single_use_battery", startBats) : ItemStack.EMPTY);
        ItemStack vehicle = TreraQaHelpers.itemStack(droneItemId, 1);
        if (vehicle.is(Items.WOODEN_HOE)) vehicle.getOrCreateTag().putInt("serial", 71);
        station.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, vehicle);

        Set<UUID> before = new HashSet<>();
        for (TransitRecord r : LogisticsLevelManager.activeTransits(level)) {
            before.add(r.id());
        }
        boolean ok = station.tryDispatch(level, true);
        qa.check(keyPrefix + ".dispatched", ok, "status=" + station.getStatusKey());
        qa.checkClose(keyPrefix + ".eu_after", startEu - expectedEuSpent, station.getStoredFe(), 1e-6);
        qa.checkEquals(keyPrefix + ".bats_after", startBats - expectedBatsSpent, station.getBatteryCount());

        // Clean up probe transit & spawned entity so target bays & activeTransits remain clean
        UUID created = null;
        for (TransitRecord r : LogisticsLevelManager.activeTransits(level)) {
            if (!before.contains(r.id())) {
                created = r.id();
                break;
            }
        }
        qa.check(keyPrefix + ".transit_created", created != null, "created=" + created);
        if ("minecraft:wooden_hoe".equals(droneItemId)) {
            var rec = LogisticsLevelManager.engine(level).getTransit(created).orElseThrow();
            var returned = DroneStacks.restore(level, TransitRecord.fromSnapshot(rec.toSnapshot()));
            qa.check("s3.addon.identity", "qa:hauler".equals(rec.vehicleId()) && rec.baseSpeed() == 1.37
                    && returned.is(Items.WOODEN_HOE) && returned.getOrCreateTag().getInt("serial") == 71,
                    returned.toString());
        }
        LogisticsLevelManager.cancelTransitAndDrop(level, created, Vec3.ZERO, false);
        AABB box = AABB.ofSize(Vec3.atCenterOf(station.getBlockPos()), 12.0, 24.0, 12.0);
        for (CargoDroneEntity drone : level.getEntitiesOfClass(CargoDroneEntity.class, box)) {
            if (created.equals(drone.getTransitId())) {
                drone.discard();
            }
        }
    }

    private void tickScenario3WaitStdDrone(ServerLevel level) {
        if (stageTicks > 250) {
            throw new AssertionError("Scenario 3 Standard Drone flight timed out");
        }
        if (LogisticsLevelManager.isTransitActive(level, s3StdDroneTransitId)) {
            return;
        }
        Map<Item, Integer> deliveredStd = TreraQaHelpers.countItemsInBlocks(level, s3CargoBContainers);
        qa.checkEquals("s3.std_drone_delivered_12_stacks", 12, deliveredStd.size());
        qa.checkEquals("s3.std_drone_delivered_96_items", 12 * 8, TreraQaHelpers.totalItemCount(deliveredStd));

        // Reset containers & CargoA Outbound (pulling_upgrade pulled leftover stacks into Outbound while Std Drone flew)
        CargoStationBlockEntity cargoA = (CargoStationBlockEntity) level.getBlockEntity(s3CargoAPos);
        for (int s = CargoStationBlockEntity.SLOT_OUTBOUND_START; s < CargoStationBlockEntity.SLOT_OUTBOUND_COUNT; s++) {
            cargoA.setItem(s, ItemStack.EMPTY);
        }
        for (BlockPos p : s3CargoAContainers) {
            TreraQaHelpers.clearContainerBlock(level, p);
        }
        for (BlockPos p : s3CargoBContainers) {
            TreraQaHelpers.clearContainerBlock(level, p);
        }
        List<ItemStack> stacks40 = TreraQaHelpers.distinctStacks(40, 8);
        for (int i = 0; i < 40; i++) {
            BlockPos dest = i < 20 ? s3CargoAContainers.get(0) : s3CargoAContainers.get(1);
            TreraQaHelpers.insertItemIntoBlock(level, dest, stacks40.get(i));
        }
        cargoA.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:heavy_transport_drone", 1));
        FeFixture.set(cargoA, 20000L);
        qa.check("s3.heavy_drone_dispatch_ok", cargoA.tryDispatch(level, true), "status=" + cargoA.getStatusKey());
        TransitRecord heavyRec = findLatestTransitFrom(level, s3CargoAPos, VehicleKind.HEAVY_DRONE);
        qa.check("s3.heavy_drone_record_found", heavyRec != null, "heavyRec=" + heavyRec);
        s3HeavyDroneTransitId = heavyRec.id();
        qa.checkClose("s3.heavy_drone_speed_050", 0.50, heavyRec.baseSpeed(), 1e-6);
        qa.check("s3.std_faster_than_heavy", 0.80 > heavyRec.baseSpeed(), "0.80 > " + heavyRec.baseSpeed());
        List<ItemStack> heavyCargo = LogisticsLevelManager.data(level).getTransitCargo(s3HeavyDroneTransitId);
        qa.checkEquals("s3.heavy_drone_carries_36_stacks", 36, heavyCargo.size());
        advance(Stage.S3_WAIT_HEAVY_DRONE_36);
    }

    private void tickScenario3WaitHeavyDrone(ServerLevel level) {
        if (stageTicks > 300) {
            throw new AssertionError("Scenario 3 Heavy Drone flight timed out");
        }
        if (LogisticsLevelManager.isTransitActive(level, s3HeavyDroneTransitId)) {
            return;
        }
        Map<Item, Integer> deliveredHeavy = TreraQaHelpers.countItemsInBlocks(level, s3CargoBContainers);
        qa.checkEquals("s3.heavy_drone_delivered_36_stacks", 36, deliveredHeavy.size());
        qa.checkEquals("s3.heavy_drone_delivered_288_items", 36 * 8, TreraQaHelpers.totalItemCount(deliveredHeavy));
        advance(Stage.S3_BAYS_AND_AUTO_RETURN_START);
    }

    private void runScenario3BaysAndAutoReturnStart(ServerLevel level) {
        // 7) 6-Bay Limit & Atomic Simultaneous Reservation
        CargoStationBlockEntity orig1 = TreraQaHelpers.placeCargoStation(level, s3BayOrig1Pos, "S3-BayOrig1");
        CargoStationBlockEntity orig2 = TreraQaHelpers.placeCargoStation(level, s3BayOrig2Pos, "S3-BayOrig2");
        CargoStationBlockEntity target = TreraQaHelpers.placeCargoStation(level, s3BayTargetPos, "S3-BayTarget");

        // Fill all 6 bays at target
        for (int bay = 0; bay < CargoStationBlockEntity.DRONE_BAY_COUNT; bay++) {
            target.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START + bay, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        }
        orig1.setTargetPos(s3BayTargetPos);
        orig1.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        orig1.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        FeFixture.set(orig1, 20000L);

        orig2.setTargetPos(s3BayTargetPos);
        orig2.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        orig2.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        FeFixture.set(orig2, 20000L);

        qa.check("s3.full_6_bays_rejects", !orig1.tryDispatch(level, true), "status=" + orig1.getStatusKey());
        qa.checkEquals("s3.full_6_bays_reason", DispatchFailure.TARGET_BAY_FULL.translationKey(), orig1.getStatusKey());

        // Free exactly 1 bay (bay 5) -> two simultaneous dispatches MUST atomically allow 1st and reject 2nd!
        target.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START + 5, ItemStack.EMPTY);
        boolean firstOk = orig1.tryDispatch(level, true);
        boolean secondOk = orig2.tryDispatch(level, true);
        qa.check("s3.atomic_bay_first_succeeds", firstOk, "firstOk=" + firstOk);
        qa.check("s3.atomic_bay_second_rejected", !secondOk, "secondOk=" + secondOk + ", status2=" + orig2.getStatusKey());
        qa.checkEquals("s3.atomic_bay_second_reason", DispatchFailure.TARGET_BAY_FULL.translationKey(), orig2.getStatusKey());
        TransitRecord bayRec = findLatestTransitFrom(level, s3BayOrig1Pos, VehicleKind.STANDARD_DRONE);
        s3BayReservedTransitId = bayRec.id();

        // 8) Auto-Return Target-Side Payment
        CargoStationBlockEntity retA = TreraQaHelpers.placeCargoStation(level, s3RetAPos, "S3-RetA");
        CargoStationBlockEntity retB = TreraQaHelpers.placeCargoStation(level, s3RetBPos, "S3-RetB");
        level.setBlock(s3RetBChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);

        retA.setTargetPos(s3RetBPos);
        retA.setAutoReturn(true);
        retA.setEnergyPriority(EnergyPriority.FE_FIRST);
        retA.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        retA.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        FeFixture.set(retA, 8000L);
        // Load 3 stacks into retA internal outgoing buffer
        List<ItemStack> retCargo = TreraQaHelpers.distinctStacks(3, 10);
        for (int i = 0; i < 3; i++) {
            retA.setItem(i, retCargo.get(i));
        }
        // Leave retB completely unpowered (0 FE, 0 batteries)
        FeFixture.set(retB, 0L);
        retB.setItem(CargoStationBlockEntity.SLOT_BATTERY, ItemStack.EMPTY);

        qa.check("s3.auto_return_outbound_dispatch_ok", retA.tryDispatch(level, true), "status=" + retA.getStatusKey());
        // Origin MUST pay ONLY outbound 800 FE (not 1600 FE)!
        qa.checkClose("s3.auto_return_origin_paid_outbound_only", 4800L, retA.getStoredFe(), 1e-6);
        TransitRecord retRec = findLatestTransitFrom(level, s3RetAPos, VehicleKind.STANDARD_DRONE);
        qa.check("s3.auto_return_record_found", retRec != null, "retRec=" + retRec);
        s3RetTransitId = retRec.id();
    }

    private void tickScenario3WaitBayAndReturnArrival(ServerLevel level) {
        if (stageTicks > 250) {
            throw new AssertionError("Scenario 3 bay-reserved or auto-return outbound timed out");
        }
        boolean bayDone = !LogisticsLevelManager.isTransitActive(level, s3BayReservedTransitId);
        Optional<TransitRecord> retOpt = LogisticsLevelManager.engine(level).getTransit(s3RetTransitId);
        boolean retWaiting = retOpt.isPresent() && retOpt.get().phase() == TransitPhase.WAITING_RETURN_ENERGY;
        if (!bayDone || !retWaiting) {
            return;
        }
        CargoStationBlockEntity bayTarget = (CargoStationBlockEntity) level.getBlockEntity(s3BayTargetPos);
        qa.checkEquals("s3.bay_target_now_6_full", 0b111111, bayTarget.getDockedBayMask());

        // retB has NO ejector_upgrade -> cargo MUST unload strictly into retB's Storage (27..53) and NOT touch adjacent chest!
        CargoStationBlockEntity retB = (CargoStationBlockEntity) level.getBlockEntity(s3RetBPos);
        Map<Item, Integer> unloadedStorageAtRetB = TreraQaHelpers.countStationStorage(retB);
        Map<Item, Integer> unloadedOutboundAtRetB = TreraQaHelpers.countStationOutbound(retB);
        Map<Item, Integer> adjacentChestAtRetB = TreraQaHelpers.countItemsInBlocks(level, List.of(s3RetBChestPos));
        qa.checkEquals("s3.auto_return_cargo_unloaded_to_storage", 30, TreraQaHelpers.totalItemCount(unloadedStorageAtRetB));
        qa.checkEquals("s3.auto_return_outbound_remained_empty", 0, TreraQaHelpers.totalItemCount(unloadedOutboundAtRetB));
        qa.checkEquals("s3.auto_return_no_ejector_chest_untouched", 0, TreraQaHelpers.totalItemCount(adjacentChestAtRetB));
        qa.checkEquals("s3.auto_return_waiting_count", 1, LogisticsLevelManager.countWaitingReturnAt(level, s3RetBPos));
        advance(Stage.S3_WAIT_UNPOWERED_HOLD);
    }

    private void tickScenario3WaitTargetPaidReturn(ServerLevel level) {
        if (stageTicks > 250) {
            throw new AssertionError("Scenario 3 target-paid auto-return timed out");
        }
        if (LogisticsLevelManager.isTransitActive(level, s3RetTransitId)) {
            return;
        }
        CargoStationBlockEntity retA = (CargoStationBlockEntity) level.getBlockEntity(s3RetAPos);
        CargoStationBlockEntity retB = (CargoStationBlockEntity) level.getBlockEntity(s3RetBPos);
        qa.checkClose("s3.auto_return_target_paid_800eu", 800L, retB.getStoredFe(), 1e-6);
        qa.check("s3.auto_return_drone_redocked_at_origin", retA.findReadyDroneBay() >= 0,
                "origin dockedMask=" + Integer.toBinaryString(retA.getDockedBayMask()));
        qa.checkEquals("s3.auto_return_waiting_count_zero", 0, LogisticsLevelManager.countWaitingReturnAt(level, s3RetBPos));
        advance(Stage.S4_SETUP_DISTANT);
    }

    // -------------------------------------------------------------------------
    // SCENARIO 4 IMPLEMENTATION: UNLOADED-CHUNK VIRTUAL TRANSIT
    // -------------------------------------------------------------------------

    private void runScenario4SetupDistant(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 4: Unloaded-Chunk Virtual Transit (X >= 320) ===");
        TreraQaHelpers.buildCanalEastWest(level, 1, 351, WATER_Y, 120);

        SmartPortBlockEntity portA = TreraQaHelpers.placeSmartPort(level, s4PortAPos, Direction.EAST, "S4-UnloadedPortA");
        SmartPortBlockEntity portB = TreraQaHelpers.placeSmartPort(level, s4PortBPos, Direction.WEST, "S4-UnloadedPortB");
        level.setBlock(s4PortAContainers.get(0), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s4PortBContainers.get(0), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s4PortBContainers.get(1), Blocks.SHULKER_BOX.defaultBlockState(), Block.UPDATE_ALL);

        // Pre-cache water route while canal chunks are present so dispatch doesn't re-probe intermediate chunks
        var route = LogisticsLevelManager.resolveWaterRoute(level, portA.getWaterBerthPos(), portB.getWaterBerthPos());
        qa.check("s4.distant_water_route_connected", route.connected(), "waypoints=" + route.waypoints().size());

        // Setup Boat + 20 stacks + 4 overclockers at Port A
        TreraQaHelpers.spawnDockedBoatAt(level, portA);
        List<ItemStack> boat20 = TreraQaHelpers.distinctStacks(20, 16);
        for (ItemStack st : boat20) {
            qa.check("s4.seed_boat_cargo", TreraQaHelpers.insertItemIntoBlock(level, s4PortAContainers.get(0), st), "seed " + st);
        }
        portA.setTargetPos(s4PortBPos);
        portA.setAutoReturn(false);
        FeFixture.set(portA, 40000L);
        portA.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:overclocker_upgrade", 4));
        portA.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START + 1, TreraQaHelpers.itemStack("mhera:pulling_upgrade", 1));
        portB.setItem(SmartPortBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:ejector_upgrade", 1));

        // Setup Cargo Stations at X=0 -> X=352 (dist = 352 <= 512 -> rf_chip_2)
        CargoStationBlockEntity stA = TreraQaHelpers.placeCargoStation(level, s4StationAPos, "S4-UnloadedStA");
        TreraQaHelpers.placeCargoStation(level, s4StationBPos, "S4-UnloadedStB");
        level.setBlock(s4StationAChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s4StationBChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);

        List<ItemStack> drone10 = TreraQaHelpers.distinctStacksOffset(20, 10, 16);
        for (ItemStack st : drone10) {
            qa.check("s4.seed_drone_cargo", TreraQaHelpers.insertItemIntoBlock(level, s4StationAChestPos, st), "seed " + st);
        }
        stA.setTargetPos(s4StationBPos);
        stA.setAutoReturn(false);
        FeFixture.set(stA, 40000L);
        stA.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_2", 1));
        stA.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        stA.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("mhera:overclocker_upgrade", 4));
        stA.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START + 1, TreraQaHelpers.itemStack("mhera:pulling_upgrade", 1));
    }

    private void tickScenario4WaitChunksUnload(ServerLevel level) {
        // Wait until intermediate chunks (chunkX 15..21) AND target chunk (chunkX 22) at chunkZ 7 and 8 are completely unloaded!
        boolean allUnloaded = true;
        int stillLoaded = 0;
        for (int cx = 15; cx <= 22; cx++) {
            for (int cz = 7; cz <= 8; cz++) {
                if (!TreraQaHelpers.isChunkCompletelyUnloaded(level, cx, cz)) {
                    allUnloaded = false;
                    stillLoaded++;
                }
            }
        }
        if (!allUnloaded) {
            if (stageTicks % 40 == 0) {
                TreraQaMod.LOGGER.info("[trera-qa] S4 waiting for distant chunks to unload (tick={}, stillLoaded={})", stageTicks, stillLoaded);
            }
            if (stageTicks > 400) {
                throw new AssertionError("Scenario 4 distant chunks (cx=15..22, cz=7..8) failed to unload after 400 ticks; stillLoaded=" + stillLoaded);
            }
            return;
        }
        qa.check("s4.distant_chunks_genuinely_unloaded_before_dispatch", true,
                "cx=15..22, cz=7..8 completely unloaded after " + stageTicks + " ticks");

        // Now dispatch BOTH Boat AND Drone while intermediate & target chunks are UNLOADED!
        SmartPortBlockEntity portA = (SmartPortBlockEntity) level.getBlockEntity(s4PortAPos);
        CargoStationBlockEntity stA = (CargoStationBlockEntity) level.getBlockEntity(s4StationAPos);
        qa.check("s4.unloaded_boat_dispatch_ok", portA.tryDispatch(level, true), "status=" + portA.getStatusKey());
        qa.check("s4.unloaded_drone_dispatch_ok", stA.tryDispatch(level, true), "status=" + stA.getStatusKey());

        TransitRecord boatRec = findLatestTransitFrom(level, s4PortAPos, VehicleKind.ELECTRIC_CARGO_BOAT);
        TransitRecord droneRec = findLatestTransitFrom(level, s4StationAPos, VehicleKind.STANDARD_DRONE);
        qa.check("s4.transits_created", boatRec != null && droneRec != null,
                "boat=" + boatRec + ", drone=" + droneRec);
        s4BoatTransitId = boatRec.id();
        s4DroneTransitId = droneRec.id();
        advance(Stage.S4_WAIT_UNLOADED_TRANSIT_ARRIVAL);
    }

    private void tickScenario4WaitUnloadedArrival(ServerLevel level) {
        if (stageTicks > 1200) {
            throw new AssertionError("Scenario 4 unloaded-chunk virtual transit timed out after 1200 ticks");
        }
        VirtualTransitEngine engine = LogisticsLevelManager.engine(level);
        Optional<TransitRecord> boatOpt = engine.getTransit(s4BoatTransitId);
        Optional<TransitRecord> droneOpt = engine.getTransit(s4DroneTransitId);
        qa.check("s4.transits_still_tracked_while_target_unloaded", boatOpt.isPresent() && droneOpt.isPresent(),
                "boatPresent=" + boatOpt.isPresent() + ", dronePresent=" + droneOpt.isPresent());
        TransitRecord boatRec = boatOpt.get();
        TransitRecord droneRec = droneOpt.get();

        // Check mid-flight unloaded-chunk virtual simulation!
        if (!s4BoatObservedUnloaded && boatRec.currentPos().x() >= 256.0 && boatRec.currentPos().x() <= 304.0) {
            int cx = boatRec.currentPos().chunkX();
            int cz = boatRec.currentPos().chunkZ();
            boolean unloaded = TreraQaHelpers.isChunkCompletelyUnloaded(level, cx, cz);
            qa.check("s4.boat_intermediate_chunk_unloaded_during_transit",
                    unloaded && !boatRec.physicalEntityLoaded(),
                    "chunk=(" + cx + "," + cz + ") unloaded=" + unloaded + ", entityLoaded=" + boatRec.physicalEntityLoaded());
            s4BoatObservedUnloaded = true;
        }
        if (!s4DroneObservedUnloaded && droneRec.currentPos().x() >= 256.0 && droneRec.currentPos().x() <= 304.0) {
            int cx = droneRec.currentPos().chunkX();
            int cz = droneRec.currentPos().chunkZ();
            boolean unloaded = TreraQaHelpers.isChunkCompletelyUnloaded(level, cx, cz);
            qa.check("s4.drone_intermediate_chunk_unloaded_during_transit",
                    unloaded && !droneRec.physicalEntityLoaded(),
                    "chunk=(" + cx + "," + cz + ") unloaded=" + unloaded + ", entityLoaded=" + droneRec.physicalEntityLoaded());
            s4DroneObservedUnloaded = true;
        }

        if (boatRec.phase() != TransitPhase.ARRIVED_UNLOADING || droneRec.phase() != TransitPhase.ARRIVED_UNLOADING) {
            return;
        }

        qa.check("s4.both_observed_unloaded_intermediate_transit",
                s4BoatObservedUnloaded && s4DroneObservedUnloaded,
                "boatObserved=" + s4BoatObservedUnloaded + ", droneObserved=" + s4DroneObservedUnloaded);
        qa.check("s4.target_chunks_still_unloaded_at_arrival",
                TreraQaHelpers.isChunkCompletelyUnloaded(level, 22, 7)
                        && TreraQaHelpers.isChunkCompletelyUnloaded(level, 22, 8),
                "target chunks (22,7) & (22,8) remained unloaded during virtual transit");
        qa.check("s4.pending_arrivals_queued",
                !engine.pendingArrivalsAt(TreraCoords.toCore(s4PortBPos)).isEmpty()
                        && !engine.pendingArrivalsAt(TreraCoords.toCore(s4StationBPos)).isEmpty(),
                "boatPending=" + engine.pendingArrivalsAt(TreraCoords.toCore(s4PortBPos)).size()
                        + ", dronePending=" + engine.pendingArrivalsAt(TreraCoords.toCore(s4StationBPos)).size());

        // Now load target chunks via temporary QA tickets so pending arrivals unload cleanly!
        s4HeldTempChunks.clear();
        for (int cx = 21; cx <= 23; cx++) {
            for (int cz = 7; cz <= 8; cz++) {
                ChunkPos cp = new ChunkPos(cx, cz);
                TreraQaHelpers.qaHoldChunk(level, cp);
                s4HeldTempChunks.add(cp);
            }
        }
        advance(Stage.S4_WAIT_TARGET_LOAD_UNLOAD);
    }

    private void tickScenario4WaitTargetLoadAndVerify(ServerLevel level) {
        if (stageTicks > 60) {
            throw new AssertionError("Scenario 4 pending arrivals did not finish unloading after target chunks loaded");
        }
        if (LogisticsLevelManager.isTransitActive(level, s4BoatTransitId)
                || LogisticsLevelManager.isTransitActive(level, s4DroneTransitId)) {
            return;
        }
        // portB has ejector_upgrade -> delivered into adjacent containers; stB has NO ejector -> delivered to Storage (27..53)!
        Map<Item, Integer> boatDelivered = TreraQaHelpers.countItemsInBlocks(level, s4PortBContainers);
        CargoStationBlockEntity stB = (CargoStationBlockEntity) level.getBlockEntity(s4StationBPos);
        Map<Item, Integer> droneDeliveredStorage = TreraQaHelpers.countStationStorage(stB);
        qa.checkEquals("s4.unloaded_boat_delivered_all_320_items", 20 * 16, TreraQaHelpers.totalItemCount(boatDelivered));
        qa.checkEquals("s4.unloaded_boat_delivered_20_stacks", 20, boatDelivered.size());
        qa.checkEquals("s4.unloaded_drone_delivered_all_160_items_storage", 10 * 16, TreraQaHelpers.totalItemCount(droneDeliveredStorage));
        qa.checkEquals("s4.unloaded_drone_delivered_10_stacks_storage", 10, droneDeliveredStorage.size());

        // Release temporary QA chunk tickets
        for (ChunkPos cp : s4HeldTempChunks) {
            TreraQaHelpers.qaReleaseChunk(level, cp);
        }
        s4HeldTempChunks.clear();
        advance(Stage.S5_SETUP);
    }

    // -------------------------------------------------------------------------
    // SCENARIO 5 IMPLEMENTATION: CHUNK LOADING UPGRADE
    // -------------------------------------------------------------------------

    private void runScenario5Setup(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 5: Chunk Loading Upgrade (trera:chunk_loading_upgrade) ===");
        CargoStationBlockEntity st = TreraQaHelpers.placeCargoStation(level, s5StationPos, "S5-ChunkLoader");
        qa.checkEquals("s5.initial_held_chunks_zero", 0, LogisticsChunkTickets.heldChunkCount(level));
        qa.check("s5.initial_inactive", !st.isChunkLoaderActive(), "inactive before upgrade");

        FeFixture.set(st, 400L);
        st.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("trera:chunk_loading_upgrade", 1));
    }

    private void runScenario5VerifyHoldAndRemove(ServerLevel level) {
        CargoStationBlockEntity st = (CargoStationBlockEntity) level.getBlockEntity(s5StationPos);
        qa.check("s5.chunk_loader_active", st.isChunkLoaderActive(),
                "active=" + st.isChunkLoaderActive() + ", fe=" + st.getStoredFe()
                        + ", held=" + LogisticsChunkTickets.heldChunkCount(level));
        qa.checkEquals("s5.held_chunk_count_9", 9, LogisticsChunkTickets.heldChunkCount(level));
        ChunkPos center = new ChunkPos(s5StationPos);
        int heldIn3x3 = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (LogisticsChunkTickets.isChunkHeld(level, new ChunkPos(center.x + dx, center.z + dz))) {
                    heldIn3x3++;
                }
            }
        }
        qa.checkEquals("s5.all_9_chunks_in_3x3_held", 9, heldIn3x3);
        qa.checkClose("s5.standby_drain_2eu_per_tick", 320L, st.getStoredFe(), 1e-6);

        // Remove upgrade -> must release all 9 tickets on next tick
        st.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, ItemStack.EMPTY);
    }

    private void runScenario5VerifyRemovedAndStartDeplete(ServerLevel level) {
        CargoStationBlockEntity st = (CargoStationBlockEntity) level.getBlockEntity(s5StationPos);
        qa.check("s5.released_on_upgrade_removal", !st.isChunkLoaderActive(), "active=" + st.isChunkLoaderActive());
        qa.checkEquals("s5.held_count_zero_after_removal", 0, LogisticsChunkTickets.heldChunkCount(level));

        // Re-insert upgrade with only 6.0 FE (enough for exactly 3 ticks, then releases on tick 4!)
        FeFixture.set(st, 24L);
        st.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, TreraQaHelpers.itemStack("trera:chunk_loading_upgrade", 1));
    }

    // -------------------------------------------------------------------------
    // SCENARIO 6 IMPLEMENTATION: MULTI-VEHICLE COLLISION AVOIDANCE
    // -------------------------------------------------------------------------

    private void runScenario6SetupAndDispatch(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 6: Multi-Vehicle Collision Avoidance ===");
        // 1) Opposing boats on shared 3-wide waterway
        TreraQaHelpers.buildCanalEastWest(level, 1, 43, WATER_Y, -40);
        SmartPortBlockEntity portA = TreraQaHelpers.placeSmartPort(level, s6PortAPos, Direction.EAST, "S6-ColPortA");
        SmartPortBlockEntity portB = TreraQaHelpers.placeSmartPort(level, s6PortBPos, Direction.WEST, "S6-ColPortB");
        level.setBlock(s6PortAChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s6PortBChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);

        TreraQaHelpers.spawnDockedBoatAt(level, portA);
        TreraQaHelpers.spawnDockedBoatAt(level, portB);

        portA.setTargetPos(s6PortBPos);
        portA.setAutoReturn(false);
        FeFixture.set(portA, 40000L);
        for (int i = 0; i < 5; i++) {
            portA.setItem(i, new ItemStack(Items.IRON_INGOT, 16));
        }

        portB.setTargetPos(s6PortAPos);
        portB.setAutoReturn(false);
        FeFixture.set(portB, 40000L);
        for (int i = 0; i < 5; i++) {
            portB.setItem(i, new ItemStack(Items.GOLD_INGOT, 16));
        }

        // Simultaneous opposing boat dispatch!
        qa.check("s6.boat_AB_dispatch", portA.tryDispatch(level, true), "statusA=" + portA.getStatusKey());
        qa.check("s6.boat_BA_dispatch", portB.tryDispatch(level, true), "statusB=" + portB.getStatusKey());
        s6BoatABId = findLatestTransitFrom(level, s6PortAPos, VehicleKind.ELECTRIC_CARGO_BOAT).id();
        s6BoatBAId = findLatestTransitFrom(level, s6PortBPos, VehicleKind.ELECTRIC_CARGO_BOAT).id();

        // 2) Opposing drones between Stations A <-> B (2 each way = 4 simultaneous drones!)
        CargoStationBlockEntity dA = TreraQaHelpers.placeCargoStation(level, s6DroneAPos, "S6-ColDroneA");
        CargoStationBlockEntity dB = TreraQaHelpers.placeCargoStation(level, s6DroneBPos, "S6-ColDroneB");
        dA.setTargetPos(s6DroneBPos);
        dA.setAutoReturn(false);
        FeFixture.set(dA, 40000L);
        dA.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        dA.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        dA.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START + 1, TreraQaHelpers.itemStack("trera:transport_drone", 1));

        dB.setTargetPos(s6DroneAPos);
        dB.setAutoReturn(false);
        FeFixture.set(dB, 40000L);
        dB.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        dB.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        dB.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START + 1, TreraQaHelpers.itemStack("trera:transport_drone", 1));

        s6DroneIds.clear();
        Set<UUID> seen = new HashSet<>();
        for (TransitRecord r : LogisticsLevelManager.activeTransits(level)) {
            seen.add(r.id());
        }
        qa.check("s6.drone_AB_1_dispatch", dA.tryDispatch(level, true), "dA1=" + dA.getStatusKey());
        qa.check("s6.drone_BA_1_dispatch", dB.tryDispatch(level, true), "dB1=" + dB.getStatusKey());
        qa.check("s6.drone_AB_2_dispatch", dA.tryDispatch(level, true), "dA2=" + dA.getStatusKey());
        qa.check("s6.drone_BA_2_dispatch", dB.tryDispatch(level, true), "dB2=" + dB.getStatusKey());
        for (TransitRecord r : LogisticsLevelManager.activeTransits(level)) {
            if (!seen.contains(r.id()) && r.vehicleKind().isDrone()) {
                s6DroneIds.add(r.id());
            }
        }
        qa.checkEquals("s6.four_opposing_drones_active", 4, s6DroneIds.size());
    }

    private void tickScenario6WaitCompletion(ServerLevel level) {
        if (stageTicks > 400) {
            throw new AssertionError("Scenario 6 opposing vehicles deadlocked/timed out after 400 ticks");
        }
        VirtualTransitEngine engine = LogisticsLevelManager.engine(level);

        // Measure boat separation every tick while both boats are moving
        Optional<TransitRecord> bAB = engine.getTransit(s6BoatABId);
        Optional<TransitRecord> bBA = engine.getTransit(s6BoatBAId);
        if (bAB.isPresent() && bBA.isPresent()
                && bAB.get().phase().isMoving() && bBA.get().phase().isMoving()) {
            Vec3d p1 = bAB.get().currentPos();
            Vec3d p2 = bBA.get().currentPos();
            double horizDist = Math.hypot(p1.x() - p2.x(), p1.z() - p2.z());
            s6MinBoatDist = Math.min(s6MinBoatDist, horizDist);
            if (p1.x() > p2.x()) {
                s6BoatsPassedEachOther = true;
            }
        }

        // Measure drone 3D separation while cruising above stations
        List<TransitRecord> activeDrones = new ArrayList<>();
        for (UUID id : s6DroneIds) {
            engine.getTransit(id).ifPresent(r -> {
                if (r.phase().isMoving() && r.currentPos().y() > SURFACE_Y + 8.0) {
                    activeDrones.add(r);
                }
            });
        }
        for (int i = 0; i < activeDrones.size(); i++) {
            for (int j = i + 1; j < activeDrones.size(); j++) {
                double d = activeDrones.get(i).currentPos().distanceTo(activeDrones.get(j).currentPos());
                s6MinDroneCruiseDist = Math.min(s6MinDroneCruiseDist, d);
            }
        }

        boolean anyActive = bAB.isPresent() || bBA.isPresent();
        for (UUID id : s6DroneIds) {
            if (engine.getTransit(id).isPresent()) {
                anyActive = true;
                break;
            }
        }
        if (anyActive) {
            return;
        }

        qa.metric("s6.min_boat_passing_dist", String.format("%.3f", s6MinBoatDist));
        qa.metric("s6.min_drone_cruise_dist", String.format("%.3f", s6MinDroneCruiseDist));
        qa.check("s6.opposing_boats_passed_no_overlap", s6BoatsPassedEachOther && s6MinBoatDist >= 0.40,
                "passed=" + s6BoatsPassedEachOther + ", minBoatDist=" + String.format("%.3f", s6MinBoatDist));
        qa.check("s6.opposing_drones_no_overlap", s6MinDroneCruiseDist >= 1.50,
                "minDroneCruiseDist=" + String.format("%.3f", s6MinDroneCruiseDist));

        // Verify cargo arrived cleanly into opposite ports' Storage zones (27..53), leaving Outbound empty!
        SmartPortBlockEntity portA = (SmartPortBlockEntity) level.getBlockEntity(s6PortAPos);
        SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(s6PortBPos);
        Map<Item, Integer> atPortBStorage = TreraQaHelpers.countStationStorage(portB);
        Map<Item, Integer> atPortAStorage = TreraQaHelpers.countStationStorage(portA);
        qa.checkEquals("s6.boat_AB_delivered_iron_storage", 80, atPortBStorage.getOrDefault(Items.IRON_INGOT, 0));
        qa.checkEquals("s6.boat_BA_delivered_gold_storage", 80, atPortAStorage.getOrDefault(Items.GOLD_INGOT, 0));
        qa.checkEquals("s6.portA_outbound_empty", 0, TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationOutbound(portA)));
        qa.checkEquals("s6.portB_outbound_empty", 0, TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationOutbound(portB)));

        // Verify all 4 opposing drones docked cleanly (2 at A, 2 at B)
        CargoStationBlockEntity dA = (CargoStationBlockEntity) level.getBlockEntity(s6DroneAPos);
        CargoStationBlockEntity dB = (CargoStationBlockEntity) level.getBlockEntity(s6DroneBPos);
        qa.checkEquals("s6.drones_docked_at_A", 2, Integer.bitCount(dA.getDockedBayMask()));
        qa.checkEquals("s6.drones_docked_at_B", 2, Integer.bitCount(dB.getDockedBayMask()));
        advance(Stage.S8_ZONE_ISOLATION_SETUP);
    }

    // -------------------------------------------------------------------------
    // SCENARIO 8 IMPLEMENTATION: 2-ZONE ISOLATION, SWAP, MIGRATION & ITEMS-FIRST
    // -------------------------------------------------------------------------

    private void runScenario8ZoneIsolationSetup(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 8: 2-Zone Isolation, Swap, NBT Migration & Items-First ===");
        FakePlayer fakePlayer = FakePlayerFactory.getMinecraft(level);

        EnergyStationChecks.setup(level, fakePlayer, qa);
        // --- 8A: External Hopper & ForgeCapabilities.ITEM_HANDLER Zone Isolation ---
        SmartPortBlockEntity hPort = TreraQaHelpers.placeSmartPort(level, s8HopperPortPos, Direction.SOUTH, "S8-HopperPort");
        // Seed Battery slot (54) and 1 Outbound stack (slot 0) + 1 Storage stack (slot 27)
        hPort.setItem(SmartPortBlockEntity.SLOT_BATTERY, TreraQaHelpers.itemStack("mhera:single_use_battery", 8));
        hPort.setItem(SmartPortBlockEntity.SLOT_OUTBOUND_START, new ItemStack(Items.COBBLESTONE, 16));
        hPort.setItem(SmartPortBlockEntity.SLOT_STORAGE_START, new ItemStack(Items.GOLD_NUGGET, 4));

        // Verify ForgeCapabilities.ITEM_HANDLER across all 6 faces + null strictly enforces 2-zone rules!
        for (Direction side : new Direction[]{null, Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            IItemHandler handler = hPort.getCapability(ForgeCapabilities.ITEM_HANDLER, side).orElse(null);
            qa.check("s8.cap_present_" + side, handler != null, "side=" + side);
            // Slot 0 (Outbound): NEVER extractable externally!
            ItemStack stealOutbound = handler.extractItem(SmartPortBlockEntity.SLOT_OUTBOUND_START, 1, true);
            qa.check("s8.cap_cannot_extract_outbound_" + side, stealOutbound.isEmpty(), "extracted=" + stealOutbound);
            // Slot 27 (Storage): NEVER insertable externally!
            ItemStack pushStorage = handler.insertItem(SmartPortBlockEntity.SLOT_STORAGE_START, new ItemStack(Items.STONE, 1), true);
            qa.checkEquals("s8.cap_cannot_insert_storage_" + side, 1, pushStorage.getCount());
            // Battery slot (index 54 in automatedSlots): NEVER extractable externally!
            ItemStack stealBat = handler.extractItem(SmartPortBlockEntity.SLOT_BATTERY, 1, true);
            qa.check("s8.cap_cannot_extract_battery_" + side, stealBat.isEmpty(), "extracted=" + stealBat);
            // Slot 27 (Storage): extractable externally!
            ItemStack pullStorage = handler.extractItem(SmartPortBlockEntity.SLOT_STORAGE_START, 1, true);
            qa.check("s8.cap_can_extract_storage_" + side, !pullStorage.isEmpty() && pullStorage.is(Items.GOLD_NUGGET),
                    "extracted=" + pullStorage);
        }

        // Fill ALL remaining Outbound slots (1..26) with 1 full stack each so Outbound is completely full (27/27)
        // except slot 0 has 16 cobblestone; then place Hoppers above (pushing 32 cobblestone + 8 dirt) and below!
        for (int i = 1; i < SmartPortBlockEntity.SLOT_OUTBOUND_COUNT; i++) {
            hPort.setItem(i, new ItemStack(Items.STONE, 64));
        }
        level.setBlock(s8HopperTopPos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN), Block.UPDATE_ALL);
        level.setBlock(s8HopperBottomPos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN), Block.UPDATE_ALL);
        // Push 4 cobblestone (merges into Outbound slot 0) + 4 dirt (cannot fit in full Outbound -> MUST NOT spill into Storage!)
        TreraQaHelpers.insertItemIntoBlock(level, s8HopperTopPos, new ItemStack(Items.COBBLESTONE, 4));
        TreraQaHelpers.insertItemIntoBlock(level, s8HopperTopPos, new ItemStack(Items.DIRT, 4));

        // --- 8B: Ejector / Pulling Upgrade Zone Isolation ---
        CargoStationBlockEntity upgSt = TreraQaHelpers.placeCargoStation(level, s8UpgStationPos, "S8-UpgradeStation");
        TreraQaHelpers.placeCargoStation(level, s8UpgDummyTargetPos, "S8-UpgradeTarget");
        level.setBlock(s8UpgWestChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s8UpgEastChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s8UpgNorthChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);

        TreraQaHelpers.insertItemIntoBlock(level, s8UpgWestChestPos, new ItemStack(Items.IRON_INGOT, 12));
        TreraQaHelpers.insertItemIntoBlock(level, s8UpgNorthChestPos, new ItemStack(Items.GOLD_INGOT, 12));
        upgSt.setItem(CargoStationBlockEntity.SLOT_OUTBOUND_START, new ItemStack(Items.EMERALD, 6));
        upgSt.setItem(CargoStationBlockEntity.SLOT_STORAGE_START, new ItemStack(Items.DIAMOND, 10));

        ItemStack pullWest = TreraFieldHelpers.configureUpgradeFace(level, fakePlayer, s8UpgStationPos, "mhera:pulling_upgrade", Direction.WEST);
        ItemStack ejectEast = TreraFieldHelpers.configureUpgradeFace(level, fakePlayer, s8UpgStationPos, "mhera:ejector_upgrade", Direction.EAST);
        upgSt.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START, pullWest);
        upgSt.setItem(CargoStationBlockEntity.SLOT_UPGRADE_START + 1, ejectEast);

        // --- 8C: Atomic Swap Button (swapCargoZones), Comparator, Menu Quick-Move & Legacy v1 NBT Migration ---
        BlockPos swapPos = new BlockPos(-34, SURFACE_Y, 0);
        SmartPortBlockEntity swapPort = TreraQaHelpers.placeSmartPort(level, swapPos, Direction.SOUTH, "S8-SwapPort");
        // Storage-only -> Comparator MUST be 0!
        swapPort.setItem(SmartPortBlockEntity.SLOT_STORAGE_START, new ItemStack(Items.DIAMOND, 16));
        swapPort.setItem(SmartPortBlockEntity.SLOT_STORAGE_START + 13, new ItemStack(Items.EMERALD, 8));
        swapPort.setItem(SmartPortBlockEntity.SLOT_STORAGE_START + 26, new ItemStack(Items.NETHERITE_INGOT, 4));
        qa.checkEquals("s8.comparator_zero_when_only_storage_filled", 0, swapPort.getCargoComparatorSignal());

        // Add distinct Outbound items -> Comparator > 0!
        swapPort.setItem(SmartPortBlockEntity.SLOT_OUTBOUND_START, new ItemStack(Items.RAW_IRON, 20));
        swapPort.setItem(SmartPortBlockEntity.SLOT_OUTBOUND_START + 13, new ItemStack(Items.RAW_COPPER, 12));
        qa.check("s8.comparator_nonzero_when_outbound_filled", swapPort.getCargoComparatorSignal() > 0,
                "signal=" + swapPort.getCargoComparatorSignal());

        // Atomic Swap!
        swapPort.swapCargoZones();
        qa.checkEquals("s8.swap_status_key", "status.trera.swapped", swapPort.getStatusKey());
        qa.check("s8.swap_slot_0_to_27",
                swapPort.getItem(0).is(Items.DIAMOND) && swapPort.getItem(0).getCount() == 16
                        && swapPort.getItem(27).is(Items.RAW_IRON) && swapPort.getItem(27).getCount() == 20,
                "slot0=" + swapPort.getItem(0) + ", slot27=" + swapPort.getItem(27));
        qa.check("s8.swap_slot_13_to_40",
                swapPort.getItem(13).is(Items.EMERALD) && swapPort.getItem(13).getCount() == 8
                        && swapPort.getItem(40).is(Items.RAW_COPPER) && swapPort.getItem(40).getCount() == 12,
                "slot13=" + swapPort.getItem(13) + ", slot40=" + swapPort.getItem(40));
        qa.check("s8.swap_slot_26_to_53",
                swapPort.getItem(26).is(Items.NETHERITE_INGOT) && swapPort.getItem(26).getCount() == 4
                        && swapPort.getItem(53).isEmpty(),
                "slot26=" + swapPort.getItem(26) + ", slot53=" + swapPort.getItem(53));

        // Verify Menu Quick-Move on SmartPortMenu & CargoStationMenu moves normal items ONLY to Outbound (0..26)!
        swapPort.clearContent();
        fakePlayer.getInventory().clearContent();
        fakePlayer.getInventory().setItem(0, new ItemStack(Items.COPPER_INGOT, 10));
        SmartPortMenu spMenu = new SmartPortMenu(1, fakePlayer.getInventory(), swapPort);
        qa.checkEquals("s8.smart_port_menu_total_slots", 95, spMenu.slots.size());
        // Player hotbar slot 0 is at menu index 59 + 27 = 86
        spMenu.quickMoveStack(fakePlayer, 86);
        qa.checkEquals("s8.smart_port_quick_move_to_outbound", 10,
                TreraQaHelpers.countStationOutbound(swapPort).getOrDefault(Items.COPPER_INGOT, 0));
        qa.checkEquals("s8.smart_port_quick_move_never_storage", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationStorage(swapPort)));
        // Fill all 27 Outbound slots -> quick-move of another item MUST NOT spill into Storage!
        for (int i = 0; i < 27; i++) {
            swapPort.setItem(i, new ItemStack(Items.STONE, 64));
        }
        fakePlayer.getInventory().setItem(0, new ItemStack(Items.DIRT, 5));
        spMenu.quickMoveStack(fakePlayer, 86);
        qa.checkEquals("s8.smart_port_quick_move_refuses_storage_when_outbound_full", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationStorage(swapPort)));
        qa.checkEquals("s8.smart_port_quick_move_left_in_player_inv", 5,
                fakePlayer.getInventory().getItem(0).getCount());

        // Same Menu Quick-Move check for CargoStationMenu (102 total slots, hotbar slot 0 at index 66 + 27 = 93)
        BlockPos qmStationPos = new BlockPos(-36, SURFACE_Y, 0);
        CargoStationBlockEntity qmStation = TreraQaHelpers.placeCargoStation(level, qmStationPos, "S8-QmStation");
        fakePlayer.getInventory().clearContent();
        fakePlayer.getInventory().setItem(0, new ItemStack(Items.IRON_INGOT, 14));
        CargoStationMenu csMenu = new CargoStationMenu(2, fakePlayer.getInventory(), qmStation);
        qa.checkEquals("s8.cargo_station_menu_total_slots", 102, csMenu.slots.size());
        csMenu.quickMoveStack(fakePlayer, 93);
        qa.checkEquals("s8.cargo_station_quick_move_to_outbound", 14,
                TreraQaHelpers.countStationOutbound(qmStation).getOrDefault(Items.IRON_INGOT, 0));
        qa.checkEquals("s8.cargo_station_quick_move_never_storage", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationStorage(qmStation)));
        fakePlayer.getInventory().clearContent();

        // Verify Legacy v1 NBT Migration (LayoutVersion absent -> clean remap with 0 lost items)!
        verifyLegacyNbtMigration(level);
    }

    private void verifyLegacyNbtMigration(ServerLevel level) {
        // 1) Legacy SmartPort (v1: 32 slots -> 0..26 cargo, 27 battery, 28..31 upgrades)
        NonNullList<ItemStack> legacyPortItems = NonNullList.withSize(32, ItemStack.EMPTY);
        legacyPortItems.set(0, new ItemStack(Items.IRON_INGOT, 11));
        legacyPortItems.set(26, new ItemStack(Items.GOLD_INGOT, 7));
        legacyPortItems.set(27, TreraQaHelpers.itemStack("mhera:single_use_battery", 12));
        legacyPortItems.set(28, TreraQaHelpers.itemStack("mhera:overclocker_upgrade", 2));
        legacyPortItems.set(31, TreraQaHelpers.itemStack("trera:chunk_loading_upgrade", 1));
        CompoundTag legacyPortTag = new CompoundTag();
        ContainerHelper.saveAllItems(legacyPortTag, legacyPortItems);
        legacyPortTag.putLong("fe", 16800L);
        legacyPortTag.putString("StationName", "Legacy Port");

        SmartPortBlockEntity migratedPort = new SmartPortBlockEntity(
                new BlockPos(-38, SURFACE_Y, 0),
                TreraRegistries.SMART_PORT_BLOCK.get().defaultBlockState()
        );
        migratedPort.load(legacyPortTag);
        qa.check("s8.migrate_port_outbound_0",
                migratedPort.getItem(0).is(Items.IRON_INGOT) && migratedPort.getItem(0).getCount() == 11,
                "slot0=" + migratedPort.getItem(0));
        qa.check("s8.migrate_port_outbound_26",
                migratedPort.getItem(26).is(Items.GOLD_INGOT) && migratedPort.getItem(26).getCount() == 7,
                "slot26=" + migratedPort.getItem(26));
        qa.checkEquals("s8.migrate_port_battery_54", 12, migratedPort.getBatteryCount());
        qa.check("s8.migrate_port_upgrade_55",
                "mhera:overclocker_upgrade".equals(TreraCoords.itemId(migratedPort.getItem(55)))
                        && migratedPort.getItem(55).getCount() == 2,
                "slot55=" + migratedPort.getItem(55));
        qa.check("s8.migrate_port_upgrade_58",
                "trera:chunk_loading_upgrade".equals(TreraCoords.itemId(migratedPort.getItem(58))),
                "slot58=" + migratedPort.getItem(58));
        qa.checkEquals("s8.migrate_port_storage_empty", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationStorage(migratedPort)));
        CompoundTag savedPortV2 = migratedPort.saveWithoutMetadata();
        qa.checkEquals("s8.migrate_port_saves_layout_v2", 2, savedPortV2.getInt("LayoutVersion"));

        // 2) Legacy CargoStation (v1: 30 slots -> 0..17 cargo, 18 RF chip, 19..24 drones, 25 battery, 26..29 upgrades)
        NonNullList<ItemStack> legacyStationItems = NonNullList.withSize(30, ItemStack.EMPTY);
        legacyStationItems.set(0, new ItemStack(Items.COPPER_INGOT, 9));
        legacyStationItems.set(17, new ItemStack(Items.DIAMOND, 5));
        legacyStationItems.set(18, TreraQaHelpers.itemStack("trera:rf_chip_2", 1));
        legacyStationItems.set(19, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        legacyStationItems.set(24, TreraQaHelpers.itemStack("trera:heavy_transport_drone", 1));
        legacyStationItems.set(25, TreraQaHelpers.itemStack("mhera:single_use_battery", 6));
        legacyStationItems.set(26, TreraQaHelpers.itemStack("mhera:transformer_upgrade", 1));
        legacyStationItems.set(29, TreraQaHelpers.itemStack("mhera:energy_storage_upgrade", 1));
        CompoundTag legacyStationTag = new CompoundTag();
        ContainerHelper.saveAllItems(legacyStationTag, legacyStationItems);
        legacyStationTag.putLong("fe", 22000L);
        legacyStationTag.putString("StationName", "Legacy Station");

        CargoStationBlockEntity migratedStation = new CargoStationBlockEntity(
                new BlockPos(-40, SURFACE_Y, 0),
                TreraRegistries.CARGO_STATION_BLOCK.get().defaultBlockState()
        );
        migratedStation.load(legacyStationTag);
        qa.check("s8.migrate_station_outbound_0",
                migratedStation.getItem(0).is(Items.COPPER_INGOT) && migratedStation.getItem(0).getCount() == 9,
                "slot0=" + migratedStation.getItem(0));
        qa.check("s8.migrate_station_outbound_17",
                migratedStation.getItem(17).is(Items.DIAMOND) && migratedStation.getItem(17).getCount() == 5,
                "slot17=" + migratedStation.getItem(17));
        qa.checkEquals("s8.migrate_station_rf_54", RfChipTier.TIER_2, migratedStation.getRfChipTier());
        qa.checkEquals("s8.migrate_station_bay0_55", VehicleKind.STANDARD_DRONE, migratedStation.getBayDroneKind(0));
        qa.checkEquals("s8.migrate_station_bay5_60", VehicleKind.HEAVY_DRONE, migratedStation.getBayDroneKind(5));
        qa.checkEquals("s8.migrate_station_battery_61", 6, migratedStation.getBatteryCount());
        qa.check("s8.migrate_station_upgrade_62",
                "mhera:transformer_upgrade".equals(TreraCoords.itemId(migratedStation.getItem(62))),
                "slot62=" + migratedStation.getItem(62));
        qa.check("s8.migrate_station_upgrade_65",
                "mhera:energy_storage_upgrade".equals(TreraCoords.itemId(migratedStation.getItem(65))),
                "slot65=" + migratedStation.getItem(65));
        CompoundTag savedStationV2 = migratedStation.saveWithoutMetadata();
        qa.checkEquals("s8.migrate_station_saves_layout_v2", 2, savedStationV2.getInt("LayoutVersion"));
    }

    private void runScenario8ZoneIsolationVerify(ServerLevel level) {
        // --- Verify 8A: Hopper push -> Outbound ONLY; Hopper pull -> Storage ONLY ---
        SmartPortBlockEntity hPort = (SmartPortBlockEntity) level.getBlockEntity(s8HopperPortPos);
        Map<Item, Integer> topHopper = TreraQaHelpers.countItemsInBlocks(level, List.of(s8HopperTopPos));
        Map<Item, Integer> bottomHopper = TreraQaHelpers.countItemsInBlocks(level, List.of(s8HopperBottomPos));
        Map<Item, Integer> portOutbound = TreraQaHelpers.countStationOutbound(hPort);
        Map<Item, Integer> portStorage = TreraQaHelpers.countStationStorage(hPort);

        // Top hopper pushed 4 cobblestone into Outbound slot 0 (16 -> 20), and 4 dirt stayed blocked in top hopper!
        qa.checkEquals("s8.hopper_pushed_cobble_to_outbound", 20, portOutbound.getOrDefault(Items.COBBLESTONE, 0));
        qa.checkEquals("s8.hopper_dirt_blocked_from_storage", 4, topHopper.getOrDefault(Items.DIRT, 0));
        qa.checkEquals("s8.hopper_never_spilled_dirt_into_storage", 0, portStorage.getOrDefault(Items.DIRT, 0));
        // Bottom hopper extracted ONLY the 4 gold nuggets from Storage, NEVER stealing cobblestone/stone from Outbound or batteries!
        qa.checkEquals("s8.hopper_extracted_storage_gold_nuggets", 4, bottomHopper.getOrDefault(Items.GOLD_NUGGET, 0));
        qa.checkEquals("s8.hopper_never_stole_outbound_cobble", 0, bottomHopper.getOrDefault(Items.COBBLESTONE, 0));
        qa.checkEquals("s8.hopper_never_stole_outbound_stone", 0, bottomHopper.getOrDefault(Items.STONE, 0));
        qa.checkEquals("s8.hopper_never_stole_battery", 8, hPort.getBatteryCount());
        qa.checkEquals("s8.storage_drained_cleanly", 0, TreraQaHelpers.totalItemCount(portStorage));

        // --- Verify 8B: Pulling upgrade -> Outbound ONLY; Ejector upgrade -> Storage ONLY ---
        CargoStationBlockEntity upgSt = (CargoStationBlockEntity) level.getBlockEntity(s8UpgStationPos);
        Map<Item, Integer> westChest = TreraQaHelpers.countItemsInBlocks(level, List.of(s8UpgWestChestPos));
        Map<Item, Integer> eastChest = TreraQaHelpers.countItemsInBlocks(level, List.of(s8UpgEastChestPos));
        Map<Item, Integer> northChest = TreraQaHelpers.countItemsInBlocks(level, List.of(s8UpgNorthChestPos));
        Map<Item, Integer> upgOutbound = TreraQaHelpers.countStationOutbound(upgSt);
        Map<Item, Integer> upgStorage = TreraQaHelpers.countStationStorage(upgSt);

        // pulling_upgrade(WEST) pulled all 12 iron_ingot strictly into Outbound (NOT Storage!) and ignored NORTH chest!
        qa.checkEquals("s8.pulling_pulled_iron_to_outbound", 12, upgOutbound.getOrDefault(Items.IRON_INGOT, 0));
        qa.checkEquals("s8.pulling_west_chest_emptied", 0, TreraQaHelpers.totalItemCount(westChest));
        qa.checkEquals("s8.pulling_ignored_unconfigured_north", 12, northChest.getOrDefault(Items.GOLD_INGOT, 0));
        qa.checkEquals("s8.pulling_never_touched_storage", 0, upgStorage.getOrDefault(Items.IRON_INGOT, 0));
        // ejector_upgrade(EAST) pushed all 10 diamond strictly from Storage into EAST chest and NEVER touched Outbound!
        qa.checkEquals("s8.ejector_pushed_storage_diamonds_to_east", 10, eastChest.getOrDefault(Items.DIAMOND, 0));
        qa.checkEquals("s8.ejector_storage_emptied", 0, TreraQaHelpers.totalItemCount(upgStorage));
        qa.checkEquals("s8.ejector_never_touched_outbound_emerald", 6, upgOutbound.getOrDefault(Items.EMERALD, 0));
        qa.checkEquals("s8.ejector_never_ejected_outbound_to_east", 0, eastChest.getOrDefault(Items.EMERALD, 0));

        // --- Verify 8B-2: Vehicle Launch NEVER ships items from Storage (27..53) & NEVER pulls chest without pulling_upgrade! ---
        upgSt.clearContent();
        TreraQaHelpers.clearContainerBlock(level, s8UpgWestChestPos);
        TreraQaHelpers.clearContainerBlock(level, s8UpgEastChestPos);
        TreraQaHelpers.insertItemIntoBlock(level, s8UpgWestChestPos, new ItemStack(Items.REDSTONE, 16));
        upgSt.setItem(CargoStationBlockEntity.SLOT_STORAGE_START, new ItemStack(Items.COPPER_INGOT, 24));
        upgSt.setTargetPos(s8UpgDummyTargetPos);
        upgSt.setAutoReturn(false);
        FeFixture.set(upgSt, 20000L);
        upgSt.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        upgSt.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        qa.check("s8.vehicle_storage_isolation_dispatched", upgSt.tryDispatch(level, true), "status=" + upgSt.getStatusKey());
        TransitRecord isoRec = findLatestTransitFrom(level, s8UpgStationPos, VehicleKind.STANDARD_DRONE);
        qa.check("s8.vehicle_storage_isolation_record", isoRec != null, "isoRec=" + isoRec);
        List<ItemStack> isoCargo = LogisticsLevelManager.data(level).getTransitCargo(isoRec.id());
        qa.checkEquals("s8.vehicle_loaded_zero_from_storage_or_chest", 0, isoCargo.size());
        qa.checkEquals("s8.storage_copper_still_untouched", 24,
                TreraQaHelpers.countStationStorage(upgSt).getOrDefault(Items.COPPER_INGOT, 0));
        qa.checkEquals("s8.adjacent_chest_redstone_untouched_without_pulling", 16,
                TreraQaHelpers.countItemsInBlocks(level, List.of(s8UpgWestChestPos)).getOrDefault(Items.REDSTONE, 0));
        // Clean up probe drone flight
        LogisticsLevelManager.cancelTransitAndDrop(level, isoRec.id(), Vec3.ZERO, false);
        for (CargoDroneEntity drone : level.getEntitiesOfClass(
                CargoDroneEntity.class, AABB.ofSize(Vec3.atCenterOf(s8UpgStationPos), 12.0, 24.0, 12.0))) {
            if (isoRec.id().equals(drone.getTransitId())) {
                drone.discard();
            }
        }
    }

    private void runScenario8ItemsBeforeVehicleSetup(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 8B: Items-Before-Drone & Items-Before-Boat Regression ===");

        EnergyStationChecks.launch(level, qa);
        // 1) Items FIRST -> Drone SECOND: put items in Outbound + redstone ON while 0 drones parked!
        CargoStationBlockEntity dOrig = TreraQaHelpers.placeCargoStation(level, s8DroneOrigPos, "S8-ItemsFirstDroneA");
        TreraQaHelpers.placeCargoStation(level, s8DroneTargetPos, "S8-ItemsFirstDroneB");
        dOrig.setTargetPos(s8DroneTargetPos);
        dOrig.setAutoReturn(false);
        FeFixture.set(dOrig, 20000L);
        dOrig.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        dOrig.setItem(CargoStationBlockEntity.SLOT_OUTBOUND_START, new ItemStack(Items.IRON_INGOT, 32));
        dOrig.setItem(CargoStationBlockEntity.SLOT_OUTBOUND_START + 1, new ItemStack(Items.GOLD_INGOT, 16));
        level.setBlock(s8DroneRedstonePos, Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);

        // 2) Items FIRST -> Boat SECOND (placed in water ~3.0m from berth, testing BOAT_DOCK_RADIUS = 3.5!)
        TreraQaHelpers.buildCanalEastWest(level, -19, -1, WATER_Y, -26);
        SmartPortBlockEntity bOrig = TreraQaHelpers.placeSmartPort(level, s8BoatWaterOrigPos, Direction.EAST, "S8-ItemsFirstBoatWaterA");
        TreraQaHelpers.placeSmartPort(level, s8BoatWaterTargetPos, Direction.WEST, "S8-ItemsFirstBoatWaterB");
        bOrig.setTargetPos(s8BoatWaterTargetPos);
        bOrig.setAutoReturn(false);
        FeFixture.set(bOrig, 40000L);
        bOrig.setItem(SmartPortBlockEntity.SLOT_OUTBOUND_START, new ItemStack(Items.COPPER_INGOT, 40));
        bOrig.setItem(SmartPortBlockEntity.SLOT_OUTBOUND_START + 1, new ItemStack(Items.COAL, 24));
        level.setBlock(s8BoatWaterRedstonePos, Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);

        // 3) Items FIRST -> Boat SECOND via right-clicking port (spawnAndDockBoat -> dispatchCooldown = 0!)
        TreraQaHelpers.buildCanalEastWest(level, -19, -1, WATER_Y, 14);
        SmartPortBlockEntity bDockOrig = TreraQaHelpers.placeSmartPort(level, s8BoatDockOrigPos, Direction.EAST, "S8-ItemsFirstBoatDockA");
        TreraQaHelpers.placeSmartPort(level, s8BoatDockTargetPos, Direction.WEST, "S8-ItemsFirstBoatDockB");
        bDockOrig.setTargetPos(s8BoatDockTargetPos);
        bDockOrig.setAutoReturn(false);
        FeFixture.set(bDockOrig, 40000L);
        bDockOrig.setItem(SmartPortBlockEntity.SLOT_OUTBOUND_START, new ItemStack(Items.DIAMOND, 18));
        level.setBlock(s8BoatDockRedstonePos, Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
    }

    private void runScenario8ItemsBeforeVehiclePlace(ServerLevel level) {
        CargoStationBlockEntity dOrig = (CargoStationBlockEntity) level.getBlockEntity(s8DroneOrigPos);
        SmartPortBlockEntity bOrig = (SmartPortBlockEntity) level.getBlockEntity(s8BoatWaterOrigPos);
        SmartPortBlockEntity bDockOrig = (SmartPortBlockEntity) level.getBlockEntity(s8BoatDockOrigPos);

        // Verify ALL THREE stations tried dispatching while redstone ON + items present and recorded NO_VEHICLE!
        qa.checkEquals("s8.items_first_drone_status_no_vehicle",
                DispatchFailure.NO_VEHICLE.translationKey(), dOrig.getStatusKey());
        qa.checkEquals("s8.items_first_boat_water_status_no_vehicle",
                DispatchFailure.NO_VEHICLE.translationKey(), bOrig.getStatusKey());
        qa.checkEquals("s8.items_first_boat_dock_status_no_vehicle",
                DispatchFailure.NO_VEHICLE.translationKey(), bDockOrig.getStatusKey());
        qa.check("s8.items_first_no_premature_transits",
                findLatestTransitFrom(level, s8DroneOrigPos, VehicleKind.STANDARD_DRONE) == null
                        && findLatestTransitFrom(level, s8BoatWaterOrigPos, VehicleKind.ELECTRIC_CARGO_BOAT) == null
                        && findLatestTransitFrom(level, s8BoatDockOrigPos, VehicleKind.ELECTRIC_CARGO_BOAT) == null,
                "0 active transits before placing vehicles");

        // Now place the Drone into bay 55 (SLOT_DRONE_BAY_START) -> MUST reset dispatchCooldown=0 & launch immediately!
        dOrig.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));

        // Now place the Boat in water ~3.0 blocks away from berth center (x = berthX + 3.0) -> tests BOAT_DOCK_RADIUS=3.5 & immediate reset!
        var berth = bOrig.refreshWaterBerth(level);
        var surf = berth.waterSurfaceCenter();
        ElectricCargoBoatEntity waterBoat = new ElectricCargoBoatEntity(TreraRegistries.ELECTRIC_CARGO_BOAT_ENTITY.get(), level);
        waterBoat.setPos(surf.x() + 3.0, surf.y(), surf.z());
        qa.check("s8.items_first_boat_spawned_at_3m", level.addFreshEntity(waterBoat),
                "spawned at offset +3.0m from berth " + berth);

        // Now place the second Boat via SmartPortBlockEntity.spawnAndDockBoat -> MUST reset dispatchCooldown=0 & launch immediately!
        FakePlayer fakePlayer = FakePlayerFactory.getMinecraft(level);
        ItemStack boatItem = TreraQaHelpers.itemStack("trera:electric_cargo_boat", 1);
        qa.check("s8.items_first_boat_spawn_and_dock_ok", bDockOrig.spawnAndDockBoat(level, fakePlayer, boatItem),
                "spawnAndDockBoat succeeded");
    }

    private void runScenario8ItemsBeforeVehicleLaunchCheck(ServerLevel level) {
        // Within 2 ticks (proving cooldown was immediately reset to 0 instead of waiting 20 ticks!), ALL 3 MUST have launched!
        TransitRecord dRec = findLatestTransitFrom(level, s8DroneOrigPos, VehicleKind.STANDARD_DRONE);
        TransitRecord bWaterRec = findLatestTransitFrom(level, s8BoatWaterOrigPos, VehicleKind.ELECTRIC_CARGO_BOAT);
        TransitRecord bDockRec = findLatestTransitFrom(level, s8BoatDockOrigPos, VehicleKind.ELECTRIC_CARGO_BOAT);

        qa.check("s8.items_first_drone_launched_immediately", dRec != null, "dRec=" + dRec);
        qa.check("s8.items_first_boat_water_3m_launched_immediately", bWaterRec != null, "bWaterRec=" + bWaterRec);
        qa.check("s8.items_first_boat_dock_launched_immediately", bDockRec != null, "bDockRec=" + bDockRec);

        s8ItemsFirstDroneId = dRec.id();
        s8ItemsFirstBoatWaterId = bWaterRec.id();
        s8ItemsFirstBoatDockId = bDockRec.id();

        // Remove redstone blocks cleanly so stations don't re-trigger after test
        level.setBlock(s8DroneRedstonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s8BoatWaterRedstonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s8BoatDockRedstonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    private void tickScenario8ItemsBeforeVehicleArrival(ServerLevel level) {
        if (stageTicks > 250) {
            throw new AssertionError("Scenario 8 items-before-vehicle deliveries timed out after 250 ticks");
        }
        if (EnergyStationChecks.inFlight(level)
                || LogisticsLevelManager.isTransitActive(level, s8ItemsFirstDroneId)
                || LogisticsLevelManager.isTransitActive(level, s8ItemsFirstBoatWaterId)
                || LogisticsLevelManager.isTransitActive(level, s8ItemsFirstBoatDockId)) {
            return;
        }

        EnergyStationChecks.verifyDelivery(level, qa);
        // Verify ALL THREE delivered cleanly into target Storage (27..53) while target Outbound (0..26) stays EMPTY!
        CargoStationBlockEntity dTarget = (CargoStationBlockEntity) level.getBlockEntity(s8DroneTargetPos);
        Map<Item, Integer> dStorage = TreraQaHelpers.countStationStorage(dTarget);
        qa.checkEquals("s8.items_first_drone_delivered_iron_storage", 32, dStorage.getOrDefault(Items.IRON_INGOT, 0));
        qa.checkEquals("s8.items_first_drone_delivered_gold_storage", 16, dStorage.getOrDefault(Items.GOLD_INGOT, 0));
        qa.checkEquals("s8.items_first_drone_target_outbound_empty", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationOutbound(dTarget)));
        qa.checkEquals("s8.items_first_drone_target_comparator_zero", 0, dTarget.getCargoComparatorSignal());

        SmartPortBlockEntity bWaterTarget = (SmartPortBlockEntity) level.getBlockEntity(s8BoatWaterTargetPos);
        Map<Item, Integer> bwStorage = TreraQaHelpers.countStationStorage(bWaterTarget);
        qa.checkEquals("s8.items_first_boat_water_delivered_copper_storage", 40, bwStorage.getOrDefault(Items.COPPER_INGOT, 0));
        qa.checkEquals("s8.items_first_boat_water_delivered_coal_storage", 24, bwStorage.getOrDefault(Items.COAL, 0));
        qa.checkEquals("s8.items_first_boat_water_target_outbound_empty", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationOutbound(bWaterTarget)));
        qa.checkEquals("s8.items_first_boat_water_target_comparator_zero", 0, bWaterTarget.getCargoComparatorSignal());

        SmartPortBlockEntity bDockTarget = (SmartPortBlockEntity) level.getBlockEntity(s8BoatDockTargetPos);
        Map<Item, Integer> bdStorage = TreraQaHelpers.countStationStorage(bDockTarget);
        qa.checkEquals("s8.items_first_boat_dock_delivered_diamond_storage", 18, bdStorage.getOrDefault(Items.DIAMOND, 0));
        qa.checkEquals("s8.items_first_boat_dock_target_outbound_empty", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationOutbound(bDockTarget)));

        advance(Stage.S9_SETUP);
    }

    // -------------------------------------------------------------------------
    // SCENARIO 9 IMPLEMENTATION: v1.2.0 COMM BASE STATION & OPERATION TERMINAL
    // -------------------------------------------------------------------------

    private void runScenario9Setup(MinecraftServer server, ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 9: v1.2.0 Comm Base Station, Operation Terminal & Remote Menus ===");
        FakePlayer player = FakePlayerFactory.getMinecraft(level);
        player.getInventory().clearContent();
        qa.check("s9.fake_player_not_creative", !player.isCreative(), "creative=" + player.isCreative());

        // 1. Block Interfaces, Item Max Stack & #mhera:cable_connectable Visual Connection + Real Machinera FE
        Block commBlock = TreraQaHelpers.requireBlock(LogisticsConstants.COMM_BASE_STATION_ID);
        Item termItem = TreraQaHelpers.requireItem(LogisticsConstants.OPERATION_TERMINAL_ID);
        qa.check("s9.comm_block_interfaces",
                commBlock instanceof CommBaseStationBlock
                        && commBlock instanceof LogisticsPowerBlock
                        && commBlock instanceof WrenchTarget,
                commBlock.getClass().getSimpleName());
        qa.checkEquals("s9.terminal_max_stack_1", 1, new ItemStack(termItem).getMaxStackSize());

        // Cable visual arm connection via #mhera:cable_connectable tag (explicitly start with all 6 arms FALSE!)
        Block cableBlock = TreraQaHelpers.requireBlock("mhera:insulated_copper_cable");
        Block genBlock = TreraQaHelpers.requireBlock("mhera:generator");
        for (int x = 23; x <= 27; x++) {
            level.setBlock(new BlockPos(x, SURFACE_Y - 1, -6), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(s9CablePos, TreraQaHelpers.withAllCableArmsFalse(cableBlock.defaultBlockState()), Block.UPDATE_ALL);
        level.setBlock(s9GenPos, genBlock.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s9CommEuPos, commBlock.defaultBlockState(), Block.UPDATE_ALL);

        BlockState cableState = level.getBlockState(s9CablePos);
        Boolean commArm = TreraQaHelpers.getCableDirectionProp(cableState, Direction.EAST);
        Boolean airArm = TreraQaHelpers.getCableDirectionProp(cableState, Direction.NORTH);
        qa.check("s9.tag_cable_connects_comm_base_station",
                Boolean.TRUE.equals(commArm) && Boolean.FALSE.equals(airArm),
                "east=" + commArm + ", north=" + airArm + ", state=" + cableState);
        qa.check("s9.mhera_generator_fueled_for_comm",
                TreraQaHelpers.insertItemIntoBlock(level, s9GenPos, new ItemStack(Items.COAL, 12)),
                "inserted 12 coal");

        // 2. Comm Base Station Dual FE (WorldPowerPort) + FE (ForgeCapabilities.ENERGY) Verification
        level.setBlock(s9CommMainPos, commBlock.defaultBlockState(), Block.UPDATE_ALL);
        CommBaseStationBlockEntity commMain = (CommBaseStationBlockEntity) level.getBlockEntity(s9CommMainPos);
        qa.check("s9.comm_be_present", commMain != null, "be=" + commMain);
        qa.checkClose("s9.comm_capacity_16000", 16000, commMain.maxCapacityFe(), 1e-6);
        qa.check("s9.comm_null_face_read_only",
                commMain.getCapability(ForgeCapabilities.ENERGY, null).resolve()
                        .map(storage -> storage.receiveEnergy(1, false) == 0).orElse(true), "null face");
        for (Direction side : Direction.values()) {
            IEnergyStorage feCap = commMain.getCapability(ForgeCapabilities.ENERGY, side).orElse(null);
            qa.check("s9.comm_fe_cap_present_" + side,
                    feCap != null && feCap.canReceive() && !feCap.canExtract() && feCap.getMaxEnergyStored() == 16000,
                    "side=" + side + ", max=" + (feCap != null ? feCap.getMaxEnergyStored() : -1));
        }
        IEnergyStorage feBlock = commMain.getCapability(ForgeCapabilities.ENERGY, Direction.UP)
                .orElseThrow(IllegalStateException::new);
        qa.checkEquals("s9.comm_fe_simulate_clamped_128", 128, feBlock.receiveEnergy(500, true));
        qa.checkClose("s9.comm_fe_simulate_leaves_eu_0", 0L, commMain.getStoredFe(), 1e-6);
        qa.checkEquals("s9.comm_fe_commit_clamped_128", 128, feBlock.receiveEnergy(500, false));
        qa.checkEquals("s9.comm_balance_128", 128L, commMain.getStoredFe());
        IEnergyStorage secondSide = commMain.getCapability(ForgeCapabilities.ENERGY, Direction.DOWN)
                .orElseThrow(IllegalStateException::new);
        qa.checkEquals("s9.comm_second_side_shared_budget", 0, secondSide.receiveEnergy(100, false));
        qa.checkEquals("s9.comm_fe_extract_always_0", 0, feBlock.extractEnergy(128, false));
        qa.checkEquals("s9.comm_shared_view", 128, secondSide.getEnergyStored());
        level.removeBlock(s9CommMainPos, false);
        qa.checkEquals("s9.removed_stale_port", 0, feBlock.receiveEnergy(128, true));
        level.setBlock(s9CommMainPos, commBlock.defaultBlockState(), Block.UPDATE_ALL);
        commMain = (CommBaseStationBlockEntity) level.getBlockEntity(s9CommMainPos);
        FeFixture.set(commMain, 15_980);
        IEnergyStorage fresh = commMain.getCapability(ForgeCapabilities.ENERGY, Direction.WEST)
                .orElseThrow(IllegalStateException::new);
        qa.checkEquals("s9.comm_fe_cap_edge_20", 20, fresh.receiveEnergy(128, false));
        qa.checkEquals("s9.comm_fe_cap_full_0", 0, fresh.receiveEnergy(128, false));
        qa.checkEquals("s9.comm_fe_stored_16000", 16000, fresh.getEnergyStored());

        // 3. Standby Drain Station Setup (6.0 FE -> ticks 1..3 online/ACTIVE, tick 4 offline/!ACTIVE)
        level.setBlock(s9CommDrainPos, commBlock.defaultBlockState(), Block.UPDATE_ALL);
        CommBaseStationBlockEntity commDrain = (CommBaseStationBlockEntity) level.getBlockEntity(s9CommDrainPos);
        FeFixture.set(commDrain, 24L);

        // Native charging accepts individual FE, without any voltage eligibility check.
        ItemStack single = new ItemStack(termItem);
        IEnergyStorage singleInput = single.getCapability(ForgeCapabilities.ENERGY)
                .orElseThrow(IllegalStateException::new);
        qa.checkEquals("s9.terminal_accepts_one_fe", 1, singleInput.receiveEnergy(1, false));
        qa.checkEquals("s9.terminal_stores_one_fe", 1, OperationTerminalItem.getStoredFe(single));
        qa.checkEquals("s9.terminal_never_discharges", 0, singleInput.extractEnergy(1, false));

        ItemStack termFe = new ItemStack(termItem);
        IEnergyStorage feItem = termFe.getCapability(ForgeCapabilities.ENERGY).orElse(null);
        qa.check("s9.terminal_fe_cap_present",
                feItem != null && feItem.canReceive() && !feItem.canExtract() && feItem.getMaxEnergyStored() == 40000,
                "maxFe=" + (feItem != null ? feItem.getMaxEnergyStored() : -1));
        qa.checkEquals("s9.terminal_fe_sim_128", 128, feItem.receiveEnergy(500, true));
        qa.checkClose("s9.terminal_fe_sim_unchanged", 0L, OperationTerminalItem.getStoredFe(termFe), 1e-6);
        qa.checkEquals("s9.terminal_fe_commit_128", 128, feItem.receiveEnergy(500, false));
        qa.checkClose("s9.terminal_fe_128", 128L, OperationTerminalItem.getStoredFe(termFe), 1e-6);
        qa.checkEquals("s9.terminal_fe_tick_exhausted", 0, feItem.receiveEnergy(24, false));
        qa.checkClose("s9.terminal_fe_total_128", 128L, OperationTerminalItem.getStoredFe(termFe), 1e-6);
        qa.checkEquals("s9.terminal_fe_extract_0", 0, feItem.extractEnergy(128, false));
        termFe = new ItemStack(termItem);
        feItem = termFe.getCapability(ForgeCapabilities.ENERGY).orElseThrow(IllegalStateException::new);
        OperationTerminalItem.setStoredFe(termFe, 39980L);
        qa.checkEquals("s9.terminal_fe_cap_edge_20", 20, feItem.receiveEnergy(128, false));
        qa.checkEquals("s9.terminal_fe_cap_full_0", 0, feItem.receiveEnergy(128, false));
        qa.checkEquals("s9.terminal_fe_stored_40000", 40000, feItem.getEnergyStored());
        qa.checkClose("s9.terminal_fe_full", 40000L, OperationTerminalItem.getStoredFe(termFe), 1e-6);

        // Binding, duplicate-bind rejection, unbinding & interactWithCommStation (normal=bind, sneak=unbind)
        ItemStack termBind = new ItemStack(termItem);
        String dim = level.dimension().location().toString();
        qa.checkEquals("s9.terminal_bind_first",
                OperationTerminalItem.BindResult.BOUND, OperationTerminalItem.bind(termBind, dim, s9CommMainPos));
        qa.check("s9.terminal_id_created", !OperationTerminalItem.getTerminalId(termBind).isBlank(),
                "id=" + OperationTerminalItem.getTerminalId(termBind));
        qa.checkEquals("s9.terminal_bind_duplicate_rejected",
                OperationTerminalItem.BindResult.ALREADY_BOUND, OperationTerminalItem.bind(termBind, dim, s9CommMainPos));
        qa.checkEquals("s9.terminal_bind_second",
                OperationTerminalItem.BindResult.BOUND, OperationTerminalItem.bind(termBind, dim, s9CommSecondPos));
        qa.checkEquals("s9.terminal_bind_count_2", 2, OperationTerminalItem.getBindings(termBind).size());
        qa.check("s9.terminal_unbind_first", OperationTerminalItem.unbind(termBind, dim, s9CommMainPos), "removed");
        qa.check("s9.terminal_unbind_duplicate_false", !OperationTerminalItem.unbind(termBind, dim, s9CommMainPos), "already gone");
        qa.checkEquals("s9.terminal_bind_count_1", 1, OperationTerminalItem.getBindings(termBind).size());

        player.setShiftKeyDown(false);
        OperationTerminalItem.interactWithCommStation(level, s9CommMainPos, player, termBind);
        qa.check("s9.terminal_interact_normal_binds", OperationTerminalItem.isBoundTo(termBind, dim, s9CommMainPos), "bound");
        player.setShiftKeyDown(true);
        OperationTerminalItem.interactWithCommStation(level, s9CommMainPos, player, termBind);
        qa.check("s9.terminal_interact_sneak_unbinds", !OperationTerminalItem.isBoundTo(termBind, dim, s9CommMainPos), "unbound");
        player.setShiftKeyDown(false);
    }

    private void tickScenario9DrainAndEu(ServerLevel level) {
        CommBaseStationBlockEntity commDrain = (CommBaseStationBlockEntity) level.getBlockEntity(s9CommDrainPos);
        if (!s9DrainTick1Checked && stageTicks >= 1) {
            BlockState st = level.getBlockState(s9CommDrainPos);
            qa.check("s9.comm_drain_tick1_4eu_active",
                    stageTicks == 1
                            && commDrain != null
                            && Math.abs(commDrain.getStoredFe() - 16L) < 1e-6
                            && commDrain.isOnline()
                            && st.getValue(CommBaseStationBlock.ACTIVE),
                    "tick=" + stageTicks + ", fe=" + (commDrain != null ? commDrain.getStoredFe() : -1)
                            + ", active=" + st.getValue(CommBaseStationBlock.ACTIVE));
            s9DrainTick1Checked = true;
        }
        if (!s9DrainTick3Checked && stageTicks >= 3) {
            BlockState st = level.getBlockState(s9CommDrainPos);
            qa.check("s9.comm_drain_tick3_0eu_still_active",
                    stageTicks == 3
                            && commDrain != null
                            && Math.abs(commDrain.getStoredFe()) < 1e-6
                            && commDrain.isOnline()
                            && st.getValue(CommBaseStationBlock.ACTIVE),
                    "tick=" + stageTicks + ", fe=" + (commDrain != null ? commDrain.getStoredFe() : -1)
                            + ", active=" + st.getValue(CommBaseStationBlock.ACTIVE));
            s9DrainTick3Checked = true;
        }
        if (!s9DrainTick4Checked && stageTicks >= 4) {
            BlockState st = level.getBlockState(s9CommDrainPos);
            qa.check("s9.comm_drain_tick4_offline_inactive",
                    stageTicks == 4
                            && commDrain != null
                            && Math.abs(commDrain.getStoredFe()) < 1e-6
                            && !commDrain.isOnline()
                            && !st.getValue(CommBaseStationBlock.ACTIVE),
                    "tick=" + stageTicks + ", online=" + (commDrain != null && commDrain.isOnline())
                            + ", active=" + st.getValue(CommBaseStationBlock.ACTIVE));
            s9DrainTick4Checked = true;
        }

        if (stageTicks < 50) {
            return;
        }

        CommBaseStationBlockEntity commEu = (CommBaseStationBlockEntity) level.getBlockEntity(s9CommEuPos);
        BlockState commEuState = level.getBlockState(s9CommEuPos);
        qa.check("s9.comm_received_real_mhera_eu",
                commEu != null
                        && commEu.getStoredFe() > 200L
                        && commEu.isOnline()
                        && commEuState.getValue(CommBaseStationBlock.ACTIVE),
                "commEu=" + (commEu != null ? commEu.getStoredFe() : -1)
                        + ", active=" + commEuState.getValue(CommBaseStationBlock.ACTIVE));
        qa.metric("s9.comm_eu_after_50t", commEu.getStoredFe());

        runScenario9AdjacencyRemoteAndDispatch(level);
        advance(Stage.S9_WAIT_REMOTE_DRONE_ARRIVAL);
    }

    private void verifyAddonTerminal(ServerLevel level, FakePlayer player, String dim, ItemStack terminal, String id) {
        var pos = TreraCoords.toCore(s9NonStationChestPos);
        var actions = new AtomicInteger();
        var target = new RemoteStationTarget() {
            @Override public RemoteStationSnapshot snapshot() {
                return new RemoteStationSnapshot(dim, pos, "qa:depot", "minecraft:chest", "Remote depot",
                        true, "", 0, 0);
            }
            @Override public boolean allowsTerminalAccess(String actor) {
                return player.getUUID().toString().equals(actor);
            }
            @Override public RemoteStationActionResult performAction(RemoteStationAction action) {
                if (!allowsTerminalAccess(action.actorId())) return RemoteStationActionResult.fail("");
                actions.incrementAndGet();
                if (RemoteStationAction.ACTION_OPEN_UI.equals(action.actionId())) {
                    player.containerMenu = net.minecraft.world.inventory.ChestMenu.threeRows(906, player.getInventory());
                }
                return RemoteStationActionResult.ok("", RemoteStationAction.ACTION_DISPATCH.equals(action.actionId()));
            }
        };
        var before = player.containerMenu;
        TransiteraApi.remoteStations().registerDirectTarget(dim, pos, target);
        try {
            var rows = TerminalSessionService.resolveTargets(player, terminal);
            qa.check("s9.addon.list", rows.stream().anyMatch(row -> row.external() && row.isConnectable()
                    && row.stationPos().equals(pos)), rows.toString());
            qa.check("s9.addon.adjacency", !AddonTerminals.open(level, player, s9CommSecondPos, s9NonStationChestPos, id)
                    && actions.get() == 0, "non-adjacent base");
            qa.check("s9.addon.open", AddonTerminals.open(level, player, s9CommMainPos, s9NonStationChestPos, id)
                    && actions.get() == 1, "open");
            OperationTerminalItem.setStoredFe(terminal, 500);
            qa.check("s9.addon.dispatch", AddonTerminals.command(level, player, s9NonStationChestPos,
                    RemoteStationAction.ACTION_DISPATCH, java.util.Map.of()) && actions.get() == 2
                    && OperationTerminalItem.getStoredFe(terminal) == 100, "billing");
            AddonTerminals.command(level, player, s9NonStationChestPos,
                    RemoteStationAction.ACTION_DISPATCH, java.util.Map.of());
            qa.check("s9.addon.balance", actions.get() == 2, "insufficient balance must reject before dispatch");
            OperationTerminalItem.setStoredFe(terminal, 500);
            TransiteraApi.remoteStations().unregisterDirectTarget(dim, pos);
            boolean blocked = AddonTerminals.command(level, player, s9NonStationChestPos,
                    RemoteStationAction.ACTION_DISPATCH, java.util.Map.of());
            boolean stillBound = AddonTerminals.command(level, player, s9NonStationChestPos,
                    RemoteStationAction.ACTION_DISPATCH, java.util.Map.of());
            qa.check("s9.addon.disconnect", blocked && !stillBound && actions.get() == 2
                    && OperationTerminalItem.getStoredFe(terminal) == 500, "disconnect before dispatch");
        } finally {
            player.containerMenu = before;
            TransiteraApi.remoteStations().unregisterDirectTarget(dim, pos);
        }
        qa.check("s9.addon.removed", !AddonTerminals.open(level, player, s9CommMainPos, s9NonStationChestPos, id),
                "removed target");
    }

    private void runScenario9AdjacencyRemoteAndDispatch(ServerLevel level) {
        FakePlayer player = FakePlayerFactory.getMinecraft(level);
        String dim = level.dimension().location().toString();
        Block commBlock = TreraQaHelpers.requireBlock(LogisticsConstants.COMM_BASE_STATION_ID);

        // Place SmartPort (EAST = horizontal), CargoStation (UP = vertical), Chest (WEST = non-station),
        // second CommBaseStation touching SmartPort (SOUTH), and CargoStation target 18 blocks east.
        SmartPortBlockEntity smartPort = TreraQaHelpers.placeSmartPort(level, s9PortAdjPos, Direction.NORTH, "S9-RemotePort");
        CargoStationBlockEntity cargoOrigin = TreraQaHelpers.placeCargoStation(level, s9CargoOriginAdjPos, "S9-RemoteCargo");
        level.setBlock(s9NonStationChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(s9CommSecondPos, commBlock.defaultBlockState(), Block.UPDATE_ALL);
        CargoStationBlockEntity cargoTarget = TreraQaHelpers.placeCargoStation(level, s9CargoTargetPos, "S9-RemoteTarget");

        CommBaseStationBlockEntity commMain = (CommBaseStationBlockEntity) level.getBlockEntity(s9CommMainPos);
        CommBaseStationBlockEntity commSecond = (CommBaseStationBlockEntity) level.getBlockEntity(s9CommSecondPos);

        // 1. 6-face adjacency (horizontal EAST + vertical UP, ignoring WEST chest)
        List<TerminalTargetResolver.AdjacentStationInfo> adjMain = commMain.findAdjacentStations(level);
        boolean hasPort = adjMain.stream().anyMatch(i ->
                i.type() == StationType.SMART_PORT
                        && i.pos().equals(TreraCoords.toCore(s9PortAdjPos))
                        && "S9-RemotePort".equals(i.customName()));
        boolean hasCargo = adjMain.stream().anyMatch(i ->
                i.type() == StationType.CARGO_STATION
                        && i.pos().equals(TreraCoords.toCore(s9CargoOriginAdjPos))
                        && "S9-RemoteCargo".equals(i.customName()));
        qa.check("s9.comm_adjacency_horizontal_and_vertical",
                adjMain.size() == 2 && hasPort && hasCargo,
                "count=" + adjMain.size() + ", adj=" + adjMain);

        // 2. Deduplication via TerminalTargetResolver & live TerminalSessionService.resolveTargets!
        player.setPos(36.5, SURFACE_Y, 30.5); // > 40 blocks away from s9CommMainPos (outside local 8-block radius!)
        player.getInventory().clearContent();
        ItemStack terminal = TreraQaHelpers.itemStack(LogisticsConstants.OPERATION_TERMINAL_ID, 1);
        OperationTerminalItem.bind(terminal, dim, s9CommMainPos);
        OperationTerminalItem.bind(terminal, dim, s9CommSecondPos);
        String terminalId = OperationTerminalItem.getOrCreateTerminalId(terminal);

        FeFixture.set(commMain, 0L); // UNPOWERED
        FeFixture.set(commSecond, 8000L); // ONLINE
        List<TerminalTargetEntry> resolvedPrefOnline = TerminalSessionService.resolveTargets(player, terminal);
        long portRowsPref = resolvedPrefOnline.stream()
                .filter(e -> e.hasStation() && e.stationPos().equals(TreraCoords.toCore(s9PortAdjPos)))
                .count();
        TerminalTargetEntry portPref = resolvedPrefOnline.stream()
                .filter(e -> e.hasStation() && e.stationPos().equals(TreraCoords.toCore(s9PortAdjPos)))
                .findFirst().orElse(null);

        FeFixture.set(commMain, 8000L); // Both ONLINE -> tie keeps earliest binding (s9CommMainPos)
        List<TerminalTargetEntry> resolvedBothOnline = TerminalSessionService.resolveTargets(player, terminal);
        TerminalTargetEntry portTie = resolvedBothOnline.stream()
                .filter(e -> e.hasStation() && e.stationPos().equals(TreraCoords.toCore(s9PortAdjPos)))
                .findFirst().orElse(null);

        AtomicInteger crossDimProbes = new AtomicInteger();
        List<TerminalTargetEntry> crossDimRows = TerminalTargetResolver.resolve(
                dim,
                TreraCoords.toCore(player.blockPosition()),
                List.of(new CommBinding("minecraft:the_nether", new BlockPos3i(0, 64, 0))),
                b -> {
                    crossDimProbes.incrementAndGet();
                    return TerminalTargetResolver.CommProbeResult.missing();
                }
        );

        qa.check("s9.resolver_dedup_prefers_online_and_binding_order",
                resolvedPrefOnline.size() == 2
                        && portRowsPref == 1
                        && portPref != null
                        && portPref.status() == CommStationStatus.ONLINE
                        && portPref.commPos().equals(TreraCoords.toCore(s9CommSecondPos))
                        && resolvedBothOnline.size() == 2
                        && portTie != null
                        && portTie.status() == CommStationStatus.ONLINE
                        && portTie.commPos().equals(TreraCoords.toCore(s9CommMainPos))
                        && crossDimProbes.get() == 0
                        && crossDimRows.size() == 1
                        && crossDimRows.get(0).status() == CommStationStatus.WRONG_DIMENSION
                        && crossDimRows.get(0).distance() == -1,
                "pref=" + resolvedPrefOnline + ", tie=" + portTie);

        // 3. Remote Read-Only Station Menus (SmartPortMenu & CargoStationMenu)
        player.getInventory().setItem(0, terminal);
        verifyAddonTerminal(level, player, dim, terminal, terminalId);
        player.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 16));
        player.getInventory().setItem(10, new ItemStack(Items.DIAMOND, 4));

        smartPort.setItem(0, new ItemStack(Items.DIAMOND, 16));
        smartPort.setItem(SmartPortBlockEntity.SLOT_STORAGE_START, new ItemStack(Items.EMERALD, 12));
        smartPort.setItem(SmartPortBlockEntity.SLOT_BATTERY, TreraQaHelpers.itemStack("mhera:single_use_battery", 2));
        cargoOrigin.setItem(0, new ItemStack(Items.GOLD_INGOT, 8));
        cargoOrigin.setItem(CargoStationBlockEntity.SLOT_STORAGE_START, new ItemStack(Items.LAPIS_LAZULI, 10));
        cargoOrigin.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        cargoOrigin.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));

        SmartPortMenu remotePortMenu = new SmartPortMenu(401, player.getInventory(), smartPort, s9CommMainPos, terminalId);
        CargoStationMenu remoteCargoMenu =
                new CargoStationMenu(402, player.getInventory(), cargoOrigin, s9CommMainPos, terminalId);

        qa.check("s9.remote_menus_valid_beyond_local_range",
                remotePortMenu.isRemoteMode()
                        && remoteCargoMenu.isRemoteMode()
                        && remotePortMenu.stillValid(player)
                        && remoteCargoMenu.stillValid(player)
                        && !smartPort.stillValid(player),
                "portValid=" + remotePortMenu.stillValid(player)
                        + ", cargoValid=" + remoteCargoMenu.stillValid(player)
                        + ", localValid=" + smartPort.stillValid(player));

        verifyScenario9ReadOnlyMenu("smart_port", remotePortMenu, SmartPortMenu.MACHINE_SLOTS,
                smartPort, Items.DIAMOND, 16, Items.EMERALD, 12, player);
        verifyScenario9ReadOnlyMenu("cargo_station", remoteCargoMenu, CargoStationMenu.MACHINE_SLOTS,
                cargoOrigin, Items.GOLD_INGOT, 8, Items.LAPIS_LAZULI, 10, player);

        // 4. Remote Config at 0 FE + 100 FE Dispatch Energy Deduction via C2SStationActionPacket.handleDispatch
        OperationTerminalItem.setStoredFe(player.getInventory().getItem(0), 0L);
        cargoOrigin.setStationName("S9-RemoteRenamed");
        cargoOrigin.toggleAutoReturn();
        cargoOrigin.toggleAutoReturn();
        cargoOrigin.toggleEnergyPriority();
        cargoOrigin.toggleEnergyPriority();
        qa.check("s9.remote_config_allowed_at_0eu",
                remoteCargoMenu.stillValid(player)
                        && "S9-RemoteRenamed".equals(cargoOrigin.getStationName())
                        && Math.abs(OperationTerminalItem.getStoredFe(player.getInventory().getItem(0))) < 1e-6,
                "name=" + cargoOrigin.getStationName());

        FeFixture.set(cargoOrigin, 20000L);
        cargoOrigin.setAutoReturn(false);
        cargoOrigin.setEnergyPriority(EnergyPriority.FE_FIRST);
        cargoOrigin.setTargetPos(s9CargoTargetPos);

        // Case A: 50 FE (< 100 FE) -> rejected with TERMINAL_INSUFFICIENT_ENERGY, 0 deducted, no launch!
        OperationTerminalItem.setStoredFe(player.getInventory().getItem(0), 200L);
        invokeRemoteDispatch1192(level, player, cargoOrigin, remoteCargoMenu);
        qa.check("s9.remote_dispatch_blocked_under_100eu",
                findLatestTransitFrom(level, s9CargoOriginAdjPos, VehicleKind.STANDARD_DRONE) == null
                        && cargoOrigin.findReadyDroneBay() >= 0
                        && DispatchFailure.TERMINAL_INSUFFICIENT_ENERGY.translationKey().equals(cargoOrigin.getStatusKey())
                        && Math.abs(OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)) - 200L) < 1e-6,
                "status=" + cargoOrigin.getStatusKey()
                        + ", termEu=" + OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)));

        // Case B: 1,000 FE + failing dispatch (no target) -> 0 FE deducted!
        OperationTerminalItem.setStoredFe(player.getInventory().getItem(0), 4000L);
        cargoOrigin.setTargetPos(null);
        invokeRemoteDispatch1192(level, player, cargoOrigin, remoteCargoMenu);
        qa.check("s9.remote_dispatch_failure_deducts_0eu",
                findLatestTransitFrom(level, s9CargoOriginAdjPos, VehicleKind.STANDARD_DRONE) == null
                        && cargoOrigin.findReadyDroneBay() >= 0
                        && DispatchFailure.NO_TARGET.translationKey().equals(cargoOrigin.getStatusKey())
                        && Math.abs(OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)) - 4000L) < 1e-6,
                "status=" + cargoOrigin.getStatusKey()
                        + ", termEu=" + OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)));

        // Case C: 1,000 FE + valid dispatch -> SUCCEEDS and drops terminal FE to EXACTLY 900 FE!
        cargoOrigin.setTargetPos(s9CargoTargetPos);
        invokeRemoteDispatch1192(level, player, cargoOrigin, remoteCargoMenu);
        TransitRecord launched = findLatestTransitFrom(level, s9CargoOriginAdjPos, VehicleKind.STANDARD_DRONE);
        qa.check("s9.remote_dispatch_success_deducts_100eu",
                launched != null
                        && cargoOrigin.findReadyDroneBay() < 0
                        && Math.abs(OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)) - 3600L) < 1e-6,
                "transit=" + launched + ", termEu=" + OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)));
        s9RemoteDroneTransitId = launched.id();

        // 5. Live Disconnect Protection
        // 5a: Removing terminal from player inventory -> immediately stillValid == false
        SmartPortMenu liveMenu1 = new SmartPortMenu(403, player.getInventory(), smartPort, s9CommMainPos, terminalId);
        boolean validBeforeDrop = liveMenu1.stillValid(player);
        ItemStack savedTerm = player.getInventory().getItem(0).copy();
        player.getInventory().setItem(0, ItemStack.EMPTY);
        boolean invalidAfterDrop = !liveMenu1.stillValid(player);
        player.getInventory().setItem(0, savedTerm);
        qa.check("s9.disconnect_removing_terminal", validBeforeDrop && invalidAfterDrop,
                "before=" + validBeforeDrop + ", invalidAfter=" + invalidAfterDrop);

        // 5b: Draining Comm Base Station FE to 0 -> immediately stillValid == false
        SmartPortMenu liveMenu2 = new SmartPortMenu(404, player.getInventory(), smartPort, s9CommMainPos, terminalId);
        boolean validBeforeDrain = liveMenu2.stillValid(player);
        FeFixture.set(commMain, 0L);
        boolean invalidAfterDrain = !liveMenu2.stillValid(player);
        FeFixture.set(commMain, 8000L);
        qa.check("s9.disconnect_draining_comm_eu", validBeforeDrain && invalidAfterDrain,
                "before=" + validBeforeDrain + ", invalidAfter=" + invalidAfterDrain);

        // 5c: Breaking Comm Base Station -> immediately stillValid == false
        SmartPortMenu liveMenu3 = new SmartPortMenu(405, player.getInventory(), smartPort, s9CommMainPos, terminalId);
        boolean validBeforeBreak = liveMenu3.stillValid(player);
        level.setBlock(s9CommMainPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        boolean invalidAfterBreak = !liveMenu3.stillValid(player);
        qa.check("s9.disconnect_breaking_comm", validBeforeBreak && invalidAfterBreak,
                "before=" + validBeforeBreak + ", invalidAfter=" + invalidAfterBreak);

        // 5d: Non-adjacent station rejected immediately
        CargoStationMenu nonAdjMenu =
                new CargoStationMenu(406, player.getInventory(), cargoTarget, s9CommSecondPos, terminalId);
        qa.check("s9.disconnect_non_adjacent_rejected", !nonAdjMenu.stillValid(player), "non-adjacent blocked");

        player.getInventory().clearContent();
    }

    private void verifyScenario9ReadOnlyMenu(
            String label,
            AbstractStationMenu menu,
            int machineSlots,
            AbstractLogisticsStationBlockEntity station,
            Item outboundItem,
            int outboundCount,
            Item storageItem,
            int storageCount,
            FakePlayer player
    ) {
        ItemStack probe = new ItemStack(Items.COBBLESTONE, 1);
        boolean allSlotsLocked = true;
        for (int i = 0; i < machineSlots; i++) {
            var slot = menu.getSlot(i);
            if (slot.mayPlace(probe)
                    || slot.mayPickup(player)
                    || slot.allowModification(player)
                    || menu.canDragTo(slot)
                    || menu.canTakeItemForPickAll(probe, slot)) {
                allSlotsLocked = false;
                break;
            }
        }

        ItemStack qmOut = menu.quickMoveStack(player, 0);
        ItemStack qmSto = menu.quickMoveStack(player, AbstractLogisticsStationBlockEntity.STORAGE_START);
        ItemStack qmPlr = menu.quickMoveStack(player, machineSlots);

        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(0, 0, ClickType.PICKUP, player);
        boolean pickupBlocked = menu.getCarried().isEmpty();

        menu.setCarried(new ItemStack(Items.IRON_INGOT, 8));
        menu.clicked(1, 0, ClickType.PICKUP, player);
        boolean placeBlocked = station.getItem(1).isEmpty()
                && menu.getCarried().is(Items.IRON_INGOT) && menu.getCarried().getCount() == 8;

        menu.setCarried(new ItemStack(outboundItem, 1));
        menu.clicked(machineSlots + 1, 0, ClickType.PICKUP_ALL, player);
        boolean pickupAllBlocked = station.getItem(0).is(outboundItem)
                && station.getItem(0).getCount() == outboundCount;

        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(machineSlots, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(0, 1, ClickType.SWAP, player);
        menu.clicked(0, 0, ClickType.THROW, player);
        menu.setCarried(ItemStack.EMPTY);

        boolean untouched = station.getItem(0).is(outboundItem)
                && station.getItem(0).getCount() == outboundCount
                && station.getItem(AbstractLogisticsStationBlockEntity.STORAGE_START).is(storageItem)
                && station.getItem(AbstractLogisticsStationBlockEntity.STORAGE_START).getCount() == storageCount
                && player.getInventory().getItem(9).is(Items.COBBLESTONE)
                && player.getInventory().getItem(9).getCount() == 16;

        qa.check("s9.readonly_" + label + "_locked",
                allSlotsLocked
                        && qmOut.isEmpty() && qmSto.isEmpty() && qmPlr.isEmpty()
                        && pickupBlocked && placeBlocked && pickupAllBlocked && untouched,
                String.format("locked=%s, qm=%s/%s/%s, pickup=%s, place=%s, pickupAll=%s, untouched=%s",
                        allSlotsLocked, qmOut.isEmpty(), qmSto.isEmpty(), qmPlr.isEmpty(),
                        pickupBlocked, placeBlocked, pickupAllBlocked, untouched));
    }

    private void tickScenario9WaitRemoteDroneArrival(ServerLevel level) {
        if (stageTicks > 250) {
            throw new AssertionError("Scenario 9 remote-dispatched drone delivery timed out after 250 ticks");
        }
        if (LogisticsLevelManager.isTransitActive(level, s9RemoteDroneTransitId)) {
            return;
        }
        CargoStationBlockEntity target = (CargoStationBlockEntity) level.getBlockEntity(s9CargoTargetPos);
        Map<Item, Integer> storage = TreraQaHelpers.countStationStorage(target);
        qa.checkEquals("s9.remote_drone_delivered_gold_storage", 8, storage.getOrDefault(Items.GOLD_INGOT, 0));
        qa.checkEquals("s9.remote_drone_target_outbound_empty", 0,
                TreraQaHelpers.totalItemCount(TreraQaHelpers.countStationOutbound(target)));
        qa.check("s9.remote_drone_docked_at_target", target.findReadyDroneBay() >= 0, "docked");

        // Cleanup Scenario 9 blocks cleanly
        for (BlockPos pos : List.of(
                s9GenPos, s9CablePos, s9CommEuPos, s9CommDrainPos, s9CommMainPos,
                s9PortAdjPos, s9CargoOriginAdjPos, s9NonStationChestPos, s9CommSecondPos, s9CargoTargetPos)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        advance(Stage.S7_WRITE_DISPATCH);
    }

    private static void invokeRemoteDispatch1192(
            ServerLevel level,
            ServerPlayer player,
            AbstractLogisticsStationBlockEntity station,
            AbstractStationMenu remoteMenu
    ) {
        try {
            Method m = C2SStationActionPacket.class.getDeclaredMethod(
                    "handleDispatch",
                    ServerLevel.class,
                    ServerPlayer.class,
                    AbstractLogisticsStationBlockEntity.class,
                    AbstractStationMenu.class
            );
            m.setAccessible(true);
            m.invoke(null, level, player, station, remoteMenu);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not invoke C2SStationActionPacket.handleDispatch", e);
        }
    }

    // -------------------------------------------------------------------------
    // SCENARIO 7 IMPLEMENTATION: COLD-RESTART / NBT PERSISTENCE
    // -------------------------------------------------------------------------

    private void runScenario7WriteDispatch(ServerLevel level) {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 7 (Write Phase): Cold-Restart / NBT Persistence ===");
        EnergyStationChecks.write(level);
        // 1) Mid-flight Boat over 80-block canal
        TreraQaHelpers.buildCanalEastWest(level, -39, 39, WATER_Y, -90);
        SmartPortBlockEntity portA = TreraQaHelpers.placeSmartPort(level, s7PortAPos, Direction.EAST, "S7-PersistPortA");
        TreraQaHelpers.placeSmartPort(level, s7PortBPos, Direction.WEST, "S7-PersistPortB");
        level.setBlock(s7PortBChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        TreraQaHelpers.spawnDockedBoatAt(level, portA);

        portA.setTargetPos(s7PortBPos);
        portA.setAutoReturn(false);
        FeFixture.set(portA, 40000L);
        List<ItemStack> boatCargo = TreraQaHelpers.distinctStacks(10, 32); // 320 items
        for (int i = 0; i < boatCargo.size(); i++) {
            portA.setItem(i, boatCargo.get(i));
        }

        // 2) Mid-flight Heavy Drone with autoReturn=true
        CargoStationBlockEntity stA = TreraQaHelpers.placeCargoStation(level, s7StationAPos, "S7-PersistStA");
        CargoStationBlockEntity stB = TreraQaHelpers.placeCargoStation(level, s7StationBPos, "S7-PersistStB");
        level.setBlock(s7StationBChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        FeFixture.set(stB, 20000L); // enough to pay Heavy Drone return leg (1600 FE) after reload!

        stA.setTargetPos(s7StationBPos);
        stA.setAutoReturn(true);
        FeFixture.set(stA, 40000L);
        stA.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        stA.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:heavy_transport_drone", 1));
        List<ItemStack> droneCargo = TreraQaHelpers.distinctStacksOffset(12, 8, 32); // 256 items
        for (int i = 0; i < droneCargo.size(); i++) {
            stA.setItem(i, droneCargo.get(i));
        }

        qa.check("s7.write_boat_dispatched", portA.tryDispatch(level, true), "portA=" + portA.getStatusKey());
        qa.check("s7.write_drone_dispatched", stA.tryDispatch(level, true), "stA=" + stA.getStatusKey());
        s7BoatTransitId = findLatestTransitFrom(level, s7PortAPos, VehicleKind.ELECTRIC_CARGO_BOAT).id();
        s7DroneTransitId = findLatestTransitFrom(level, s7StationAPos, VehicleKind.HEAVY_DRONE).id();

        ServerLevel nether = riftLevel(level);
        CargoStationBlockEntity home = TreraQaHelpers.placeCargoStation(level, riftHome, "Rift Home");
        CargoStationBlockEntity away = TreraQaHelpers.placeCargoStation(nether, riftAway, "Rift Away");
        home.setItem(CargoStationBlockEntity.SLOT_RF_CHIP, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        home.setItem(CargoStationBlockEntity.SLOT_DRONE_BAY_START, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        int slot = CargoStationBlockEntity.SLOT_UPGRADE_START;
        ItemStack boosters = TreraQaHelpers.itemStack("trera:signal_amplifier_upgrade", 4);
        home.setItem(slot, boosters.copy());
        home.setItem(slot + 1, TreraQaHelpers.itemStack("trera:dimension_rift_upgrade", 1));
        home.setItem(0, new ItemStack(Items.AMETHYST_SHARD, 17));
        home.setAutoReturn(true);
        FeFixture.set(home, 57_000);
        FeFixture.set(away, 57_000);
        home.cycleTarget(level, -1);
        var sync = home.buildSyncPacket(level);
        qa.check("s7.rift.selection_and_limit", riftAway.equals(sync.targetPos()) && sync.rfRange() == 4096
                && !home.canPlaceItem(slot + 2, boosters) && "minecraft:the_nether".equals(sync.targetDimension()),
                "selected=" + sync.targetDimension() + " " + sync.targetPos());
        qa.check("s7.rift.launch", home.tryDispatch(level, true) && home.getStoredFe() == 1000,
                "status=" + home.getStatusKey());
        s7RiftId = findLatestTransitFrom(nether, riftHome, VehicleKind.STANDARD_DRONE).id();
    }

    private void runScenario7WriteSaveAndHalt(MinecraftServer server, ServerLevel level) throws Exception {
        LogisticsSavedData data = LogisticsLevelManager.data(level);
        Optional<TransitRecord> boatOpt = data.transitEngine().getTransit(s7BoatTransitId);
        Optional<TransitRecord> droneOpt = data.transitEngine().getTransit(s7DroneTransitId);
        qa.check("s7.write_boat_midflight",
                boatOpt.isPresent() && boatOpt.get().phase() == TransitPhase.EN_ROUTE_OUTBOUND,
                "boat=" + boatOpt.map(r -> r.phase() + "@" + r.currentPos()).orElse("missing"));
        qa.check("s7.write_drone_midflight",
                droneOpt.isPresent() && droneOpt.get().phase() == TransitPhase.EN_ROUTE_OUTBOUND,
                "drone=" + droneOpt.map(r -> r.phase() + "@" + r.currentPos()).orElse("missing"));
        qa.checkEquals("s7.write_boat_cargo_stacks", 10, data.getTransitCargo(s7BoatTransitId).size());
        qa.checkEquals("s7.write_drone_cargo_stacks", 8, data.getTransitCargo(s7DroneTransitId).size());

        // Persist a charged Comm Base Station + a bound & charged Operation Terminal inside a Chest!
        Block commBlock = TreraQaHelpers.requireBlock(LogisticsConstants.COMM_BASE_STATION_ID);
        level.setBlock(s7CommStationPos,
                commBlock.defaultBlockState().setValue(CommBaseStationBlock.ACTIVE, true),
                Block.UPDATE_ALL);
        CommBaseStationBlockEntity persistComm = (CommBaseStationBlockEntity) level.getBlockEntity(s7CommStationPos);
        FeFixture.set(persistComm, S7_EXPECTED_COMM_FE);

        level.setBlock(s7TerminalChestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        ChestBlockEntity termChest = (ChestBlockEntity) level.getBlockEntity(s7TerminalChestPos);
        String dim = level.dimension().location().toString();
        ItemStack persistTerm = TreraQaHelpers.itemStack(LogisticsConstants.OPERATION_TERMINAL_ID, 1);
        OperationTerminalItem.setStoredFe(persistTerm, S7_EXPECTED_TERMINAL_FE);
        OperationTerminalItem.bind(persistTerm, dim, s7CommStationPos);
        OperationTerminalItem.bind(persistTerm, dim, s7PortAPos);
        String savedTermId = OperationTerminalItem.getOrCreateTerminalId(persistTerm);
        termChest.setItem(0, persistTerm);
        termChest.setChanged();

        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("persist.boat.id", s7BoatTransitId.toString());
        extra.put("persist.drone.id", s7DroneTransitId.toString());
        extra.put("persist.rift.id", s7RiftId.toString());
        extra.put("persist.boat.expectedItems", Integer.toString(s7ExpectedBoatItems));
        extra.put("persist.drone.expectedItems", Integer.toString(s7ExpectedDroneItems));
        extra.put("persist.boat.savedX", Double.toString(boatOpt.get().currentPos().x()));
        extra.put("persist.drone.savedX", Double.toString(droneOpt.get().currentPos().x()));
        extra.put("persist.comm.fe", Double.toString(S7_EXPECTED_COMM_FE));
        extra.put("persist.terminal.id", savedTermId);
        extra.put("persist.terminal.fe", Double.toString(S7_EXPECTED_TERMINAL_FE));

        // Force flush world + SavedData cleanly before halting!
        data.setDirty();
        server.saveEverything(false, true, true);
        qa.writePassedReport(WRITE_REPORT, extra);
        TreraQaMod.LOGGER.info("[trera-qa] Write phase COMPLETE ({} checks PASSED). Halting server for cold restart...",
                qa.passedCount());
        finished = true;
        advance(Stage.DONE);
        server.halt(false);
    }

    private void runScenario7ReadVerifyReloaded(ServerLevel level) throws Exception {
        TreraQaMod.LOGGER.info("[trera-qa] === Scenario 7 (Read Phase): Cold-Restart Verification ===");
        qa.check("s7.read_write_report_exists", Files.isRegularFile(WRITE_REPORT), WRITE_REPORT.toString());
        Properties prev = new Properties();
        try (Reader r = Files.newBufferedReader(WRITE_REPORT)) {
            prev.load(r);
        }
        s7BoatTransitId = UUID.fromString(prev.getProperty("persist.boat.id"));
        s7DroneTransitId = UUID.fromString(prev.getProperty("persist.drone.id"));
        s7RiftId = UUID.fromString(prev.getProperty("persist.rift.id"));
        var landing = LogisticsLevelManager.data(riftLevel(level));
        var flight = landing.transitEngine().getTransit(s7RiftId).orElseThrow();
        qa.check("s7.rift.restore", flight.isRiftAscent() && flight.segmentProgress() > 0
                && landing.getTransitCargo(s7RiftId).stream().mapToInt(ItemStack::getCount).sum() == 17
                && landing.stationRegistry().reservedBayFor(flight.targetPos(), s7RiftId).isPresent(),
                "progress=" + flight.segmentProgress());
        s7ExpectedBoatItems = Integer.parseInt(prev.getProperty("persist.boat.expectedItems"));
        s7ExpectedDroneItems = Integer.parseInt(prev.getProperty("persist.drone.expectedItems"));
        double savedCommEu = Double.parseDouble(prev.getProperty("persist.comm.fe"));
        String savedTermId = prev.getProperty("persist.terminal.id");
        double savedTermEu = Double.parseDouble(prev.getProperty("persist.terminal.fe"));

        LogisticsSavedData data = LogisticsLevelManager.data(level);
        StationRegistry reg = data.stationRegistry();
        qa.check("s7.read_stations_reloaded",
                reg.get(TreraCoords.toCore(s7PortAPos)).isPresent()
                        && reg.get(TreraCoords.toCore(s7PortBPos)).isPresent()
                        && reg.get(TreraCoords.toCore(s7StationAPos)).isPresent()
                        && reg.get(TreraCoords.toCore(s7StationBPos)).isPresent(),
                "total reloaded stations=" + reg.snapshot().size());

        Optional<TransitRecord> boatOpt = data.transitEngine().getTransit(s7BoatTransitId);
        Optional<TransitRecord> droneOpt = data.transitEngine().getTransit(s7DroneTransitId);
        qa.check("s7.read_boat_transit_survived_cold_restart",
                boatOpt.isPresent() && boatOpt.get().phase() == TransitPhase.EN_ROUTE_OUTBOUND,
                "boat=" + boatOpt.map(r -> r.phase() + "@" + r.currentPos()).orElse("missing"));
        qa.check("s7.read_drone_transit_survived_cold_restart",
                droneOpt.isPresent() && droneOpt.get().phase() == TransitPhase.EN_ROUTE_OUTBOUND,
                "drone=" + droneOpt.map(r -> r.phase() + "@" + r.currentPos()).orElse("missing"));

        int boatCargoCount = data.getTransitCargo(s7BoatTransitId).stream().mapToInt(ItemStack::getCount).sum();
        int droneCargoCount = data.getTransitCargo(s7DroneTransitId).stream().mapToInt(ItemStack::getCount).sum();
        qa.checkEquals("s7.read_boat_cargo_intact_after_restart", s7ExpectedBoatItems, boatCargoCount);
        qa.checkEquals("s7.read_drone_cargo_intact_after_restart", s7ExpectedDroneItems, droneCargoCount);

        // Verify Comm Base Station FE + Operation Terminal ID/FE/bindings survived cold restart!
        CommBaseStationBlockEntity reloadedComm = (CommBaseStationBlockEntity) level.getBlockEntity(s7CommStationPos);
        qa.check("s7.read_comm_base_station_eu_survived_cold_restart",
                reloadedComm != null
                        && reloadedComm.getStoredFe() <= savedCommEu + 1e-6
                        && reloadedComm.getStoredFe() >= savedCommEu - 120L
                        && reloadedComm.isOnline()
                        && level.getBlockState(s7CommStationPos).getValue(CommBaseStationBlock.ACTIVE),
                "reloadedCommEu=" + (reloadedComm != null ? reloadedComm.getStoredFe() : -1)
                        + " (saved=" + savedCommEu + ")");

        reloadedCommFe = reloadedComm.getStoredFe();
        ChestBlockEntity reloadedChest = (ChestBlockEntity) level.getBlockEntity(s7TerminalChestPos);
        ItemStack reloadedTerm = reloadedChest != null ? reloadedChest.getItem(0) : ItemStack.EMPTY;
        String dim = level.dimension().location().toString();
        List<CommBinding> reloadedBindings = OperationTerminalItem.getBindings(reloadedTerm);
        qa.check("s7.read_operation_terminal_survived_cold_restart",
                !reloadedTerm.isEmpty()
                        && reloadedTerm.getItem() instanceof OperationTerminalItem
                        && savedTermId.equals(OperationTerminalItem.getTerminalId(reloadedTerm))
                        && Math.abs(OperationTerminalItem.getStoredFe(reloadedTerm) - savedTermEu) < 1e-6
                        && reloadedBindings.size() == 2
                        && OperationTerminalItem.isBoundTo(reloadedTerm, dim, s7CommStationPos)
                        && OperationTerminalItem.isBoundTo(reloadedTerm, dim, s7PortAPos),
                "termId=" + OperationTerminalItem.getTerminalId(reloadedTerm)
                        + ", fe=" + OperationTerminalItem.getStoredFe(reloadedTerm)
                        + ", bindings=" + reloadedBindings.size());
    }

    private void tickScenario7ReadWaitCompletion(MinecraftServer server, ServerLevel level) throws Exception {
        if (stageTicks > 650) {
            throw new AssertionError("Scenario 7 persisted transits did not complete within 650 ticks after cold restart");
        }
        if (LogisticsLevelManager.engine(riftLevel(level)).getTransit(s7RiftId).isPresent()
                || LogisticsLevelManager.engine(level).getTransit(s7RiftId).isPresent()
                || LogisticsLevelManager.isTransitActive(level, s7BoatTransitId)
                || LogisticsLevelManager.isTransitActive(level, s7DroneTransitId)) {
            return;
        }
        EnergyStationChecks.read(level, qa);
        // Verify 100% cargo delivered cleanly into target Storage (27..53) & zero duplicates!
        SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(s7PortBPos);
        CargoStationBlockEntity stA = (CargoStationBlockEntity) level.getBlockEntity(s7StationAPos);
        CargoStationBlockEntity stB = (CargoStationBlockEntity) level.getBlockEntity(s7StationBPos);
        Map<Item, Integer> boatDelivered = TreraQaHelpers.countStationStorage(portB);
        Map<Item, Integer> droneDelivered = TreraQaHelpers.countStationStorage(stB);
        qa.checkEquals("s7.read_boat_delivered_all_items", s7ExpectedBoatItems, TreraQaHelpers.totalItemCount(boatDelivered));
        qa.checkEquals("s7.read_drone_delivered_all_items", s7ExpectedDroneItems, TreraQaHelpers.totalItemCount(droneDelivered));

        CargoStationBlockEntity home = (CargoStationBlockEntity) level.getBlockEntity(riftHome);
        CargoStationBlockEntity away = (CargoStationBlockEntity) riftLevel(level).getBlockEntity(riftAway);
        qa.check("s7.rift.deliver_once_and_return", home.getStoredFe() == 1000 && away.getStoredFe() == 1000
                && "minecraft:the_nether".equals(home.getTargetDimension())
                && Integer.bitCount(home.getDockedBayMask()) == 1 && away.getDockedBayMask() == 0
                && TreraQaHelpers.countStationStorage(away).getOrDefault(Items.AMETHYST_SHARD, 0) == 17,
                "home=" + home.getStoredFe() + ", away=" + away.getStoredFe());
        qa.check("s7.read_boat_docked_at_target", portB.findDockedBoat(level) != null, "boat docked cleanly");
        AABB canalBox = new AABB(-45, WATER_Y - 2, -95, 45, WATER_Y + 4, -85);
        int boatCount = level.getEntitiesOfClass(ElectricCargoBoatEntity.class, canalBox).size();
        qa.checkEquals("s7.read_no_duplicate_boats_after_restart", 1, boatCount);

        qa.check("s7.read_heavy_drone_auto_returned_to_origin",
                stA.findReadyDroneBay() >= 0 && stA.getBayDroneKind(stA.findReadyDroneBay()) == VehicleKind.HEAVY_DRONE,
                "stA dockedMask=" + Integer.toBinaryString(stA.getDockedBayMask()));
        qa.checkClose("s7.read_target_paid_heavy_return_1600eu", 13600L, stB.getStoredFe(), 1e-6);

        CommBaseStationBlockEntity postComm = (CommBaseStationBlockEntity) level.getBlockEntity(s7CommStationPos);
        // Earlier flights affect the altitude and duration of this run. Check every elapsed tick.
        long expectedFe = reloadedCommFe - (long) stageTicks * LogisticsConstants.COMM_BASE_STANDBY_FE_PER_TICK;
        qa.check("s7.read_comm_base_station_ticks_after_restart",
                postComm != null
                        && postComm.getStoredFe() == expectedFe
                        && postComm.isOnline()
                        && level.getBlockState(s7CommStationPos).getValue(CommBaseStationBlock.ACTIVE),
                "expectedFe=" + expectedFe + ", ticks=" + stageTicks + ", actualFe="
                        + (postComm != null ? postComm.getStoredFe() : -1));

        qa.writePassedReport(READ_REPORT, Map.of());
        TreraQaMod.LOGGER.info("[trera-qa] Read phase COMPLETE ({} checks PASSED). Halting server...", qa.passedCount());
        finished = true;
        advance(Stage.DONE);
        server.halt(false);
    }

    // -------------------------------------------------------------------------
    // HELPERS
    // -------------------------------------------------------------------------

    private static TransitRecord findLatestTransitFrom(ServerLevel level, BlockPos origin, VehicleKind kind) {
        BlockPos3i core = TreraCoords.toCore(origin);
        TransitRecord found = null;
        for (TransitRecord rec : LogisticsLevelManager.activeTransits(level)) {
            if (rec.originPos().equals(core) && rec.vehicleKind() == kind) {
                found = rec;
            }
        }
        return found;
    }

    private static ElectricCargoBoatEntity findBoatByTransit(ServerLevel level, UUID transitId) {
        AABB wide = new AABB(-60, WATER_Y - 5, -120, 400, WATER_Y + 10, 200);
        for (ElectricCargoBoatEntity boat : level.getEntitiesOfClass(ElectricCargoBoatEntity.class, wide)) {
            if (transitId.equals(boat.getTransitId())) {
                return boat;
            }
        }
        return null;
    }
}
