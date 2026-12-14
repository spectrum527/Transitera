package com.transitera.trera.qa;

import com.machinera.mhera.gameplay.IndustrialMachine;
import com.machinera.mhera.wrench.WrenchTarget;
import com.transitera.trera.TreraRegistries;
import com.transitera.trera.block.CommBaseStationBlock;
import com.transitera.trera.block.LogisticsPowerBlock;
import com.transitera.trera.block.SmartPortBlock;
import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.blockentity.SmartPortBlockEntity;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.CommBinding;
import com.transitera.trera.core.CommStationStatus;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TerminalTargetEntry;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.item.OperationTerminalItem;
import com.transitera.trera.menu.AbstractLogisticsStationMenu;
import com.transitera.trera.menu.CargoStationMenu;
import com.transitera.trera.menu.SmartPortMenu;
import com.transitera.trera.network.TreraNetwork;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.world.LogisticsLevelManager;
import com.transitera.trera.world.LogisticsSavedData;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * Suite 9: Comprehensive v1.2.0 Communication Base Station &amp; Operation Terminal live E2E QA suite.
 * <ol>
 *   <li>Registry, Crafting Recipes, Block Interfaces ({@link LogisticsPowerBlock}, {@link WrenchTarget}),
 *       and {@code #mhera:cable_connectable} visual connection + real Machinera Generator FE flow (both placement orders)</li>
 *   <li>Comm Base Station dual FE ({@code WorldPowerPort}/{@code EuBuffer}) + FE block capability
 *       (LV 128 FE/t = 128 FE/t, 4,000 FE = 16,000 FE, 1 FE = 4 FE, rollback/simulate safety),
 *       exact 8 FE/t standby drain &amp; {@code ACTIVE} blockstate lifecycle</li>
 *   <li>Operation Terminal dual FE ({@code EuItem} adapter via {@link EuItems}) + FE item capability (LV 128 FE/t = 128 FE/t,
 *       10,000 FE = 40,000 FE), binding, duplicate-bind rejection, and unbinding</li>
 *   <li>6-face adjacency discovery (horizontal + vertical) &amp; multi-comm deduplication in
 *       {@link TerminalTargetResolver}</li>
 *   <li>Remote read-only {@link SmartPortMenu} &amp; {@link CargoStationMenu} enforcement (every slot locked,
 *       click/quickMove/pickupAll/swap/throw blocked), 0 FE remote config, 100 FE dispatch energy charging
 *       (50 FE blocked, 1,000 FE failed = 0 deducted, 1,000 FE valid = -100 FE + delivery), and live disconnect</li>
 * </ol>
 */
public final class Suite9RemoteTerminal {

    // Cable connection & real Machinera Generator FE flow (chunks cx=7, cz=0)
    private static final BlockPos GEN_A = new BlockPos(116, 64, 6);
    private static final BlockPos CABLE_A = new BlockPos(117, 64, 6);
    private static final BlockPos COMM_A = new BlockPos(118, 64, 6);

    private static final BlockPos GEN_B = new BlockPos(116, 64, 10);
    private static final BlockPos CABLE_B = new BlockPos(117, 64, 10);
    private static final BlockPos COMM_B = new BlockPos(118, 64, 10);

    // Standby drain verification station (no external power)
    private static final BlockPos COMM_DRAIN = new BlockPos(124, 64, 16);

    // Adjacency, deduplication, remote read-only menus, dispatch & disconnect
    private static final BlockPos COMM_MAIN = new BlockPos(128, 64, 16);
    private static final BlockPos SMART_PORT_ADJ = COMM_MAIN.east();
    private static final BlockPos CARGO_ORIGIN_ADJ = COMM_MAIN.above();
    private static final BlockPos NON_STATION_CHEST = COMM_MAIN.west();
    private static final BlockPos COMM_SECOND = SMART_PORT_ADJ.south();
    private static final BlockPos CARGO_TARGET = new BlockPos(146, 64, 16);

    private enum Stage {
        FORCE_CHUNKS,
        WAIT_CHUNKS_AND_SETUP,
        VERIFY_DRAIN_AND_REAL_EU,
        WAIT_REMOTE_DRONE_ARRIVAL,
        DONE
    }

    private Stage stage = Stage.FORCE_CHUNKS;
    private int stageStartTick = 0;
    private boolean drainTick1Checked = false;
    private boolean drainTick3Checked = false;
    private boolean drainTick4Checked = false;
    private UUID remoteDroneTransitId;

    public boolean tick(ServerLevel level, int tick, QaChecks checks) {
        return switch (stage) {
            case FORCE_CHUNKS -> {
                QaChecks.setChunkRangeForced(level, 7, 9, 0, 2, true);
                stage = Stage.WAIT_CHUNKS_AND_SETUP;
                stageStartTick = tick;
                yield false;
            }
            case WAIT_CHUNKS_AND_SETUP -> {
                if (!TreraNative.isChunkEntityTicking(level, 7, 0)
                        || !TreraNative.isChunkEntityTicking(level, 8, 1)
                        || !TreraNative.isChunkEntityTicking(level, 9, 1)) {
                    if (tick - stageStartTick > 500) {
                        throw new AssertionError("Timeout waiting for Suite 9 chunks to become entity-ticking");
                    }
                    yield false;
                }
                runSetupChecks(level, tick, checks);
                stage = Stage.VERIFY_DRAIN_AND_REAL_EU;
                stageStartTick = tick;
                yield false;
            }
            case VERIFY_DRAIN_AND_REAL_EU -> {
                tickDrainAndRealEu(level, tick, checks);
                yield false;
            }
            case WAIT_REMOTE_DRONE_ARRIVAL -> {
                tickWaitRemoteDroneArrival(level, tick, checks);
                yield stage == Stage.DONE;
            }
            case DONE -> true;
        };
    }

    private void runSetupChecks(ServerLevel level, int tick, QaChecks checks) {
        MinecraftServer server = level.getServer();
        FakePlayer player = FakePlayerFactory.getMinecraft(level);
        player.getInventory().clearContent();
        checks.check("s9.env.fake_player_not_creative", !player.isCreative(), "creative=" + player.isCreative());

        // 1. Registries, Block Interfaces & Live Crafting Recipes
        checks.check("s9.reg.comm_base_station_present",
                QaChecks.hasBlock(LogisticsConstants.COMM_BASE_STATION_ID)
                        && QaChecks.hasBlockEntity(LogisticsConstants.COMM_BASE_STATION_ID)
                        && QaChecks.hasItem(LogisticsConstants.COMM_BASE_STATION_ID));
        checks.check("s9.reg.operation_terminal_present",
                QaChecks.hasItem(LogisticsConstants.OPERATION_TERMINAL_ID)
                        && new ItemStack(QaChecks.item(LogisticsConstants.OPERATION_TERMINAL_ID)).getMaxStackSize() == 1);

        Block commBlock = QaChecks.block(LogisticsConstants.COMM_BASE_STATION_ID);
        checks.check("s9.block.interfaces_power_and_wrench",
                commBlock instanceof CommBaseStationBlock
                        && commBlock instanceof LogisticsPowerBlock
                        && commBlock instanceof WrenchTarget,
                commBlock.getClass().getSimpleName());

        Set<String> liveRecipes = QaPlatform.allRecipeIds(server);
        verifyRecipeCraft(level, player, liveRecipes, checks,
                LogisticsConstants.COMM_BASE_STATION_ID,
                new String[]{"CFC", "IMI", "WBW"},
                Map.of(
                        'C', "mhera:circuit",
                        'F', "mhera:frequency_transmitter",
                        'I', "mhera:iron_plate",
                        'M', "mhera:machine",
                        'W', "mhera:insulated_copper_cable",
                        'B', "mhera:re_battery"
                ));
        verifyRecipeCraft(level, player, liveRecipes, checks,
                LogisticsConstants.OPERATION_TERMINAL_ID,
                new String[]{"IGI", "CFC", "WBW"},
                Map.of(
                        'I', "mhera:iron_plate",
                        'G', "minecraft:glass_pane",
                        'C', "mhera:circuit",
                        'F', "mhera:frequency_transmitter",
                        'W', "mhera:insulated_copper_cable",
                        'B', "mhera:re_battery"
                ));

        // 2. #mhera:cable_connectable visual connection (both placement orders!) + real Machinera Generator FE flow
        // Order A: cable first, then CommBaseStation -> updateShape
        QaChecks.survivalPlace(level, player, "mhera:generator", GEN_A);
        QaChecks.survivalPlace(level, player, "mhera:insulated_copper_cable", CABLE_A);
        level.setBlockAndUpdate(COMM_A, commBlock.defaultBlockState());
        BlockState cableAState = level.getBlockState(CABLE_A);
        checks.check("s9.tag.cable_connects_comm_via_update",
                cableAState.hasProperty(BlockStateProperties.EAST) && cableAState.getValue(BlockStateProperties.EAST),
                "state=" + cableAState);

        // Order B: CommBaseStation first, then survival-placed cable -> getStateForPlacement
        QaChecks.survivalPlace(level, player, "mhera:generator", GEN_B);
        level.setBlockAndUpdate(COMM_B, commBlock.defaultBlockState());
        QaChecks.survivalPlace(level, player, "mhera:insulated_copper_cable", CABLE_B);
        BlockState cableBState = level.getBlockState(CABLE_B);
        checks.check("s9.tag.cable_connects_comm_via_placement",
                cableBState.hasProperty(BlockStateProperties.EAST) && cableBState.getValue(BlockStateProperties.EAST),
                "state=" + cableBState);

        IndustrialMachine genABe = (IndustrialMachine) level.getBlockEntity(GEN_A);
        checks.check("s9.mhera.generator_primed_for_comm", genABe != null);
        genABe.setItem(0, new ItemStack(Items.COAL, 8));

        // 3. Comm Base Station Dual FE + FE Power Capability Checks
        level.setBlockAndUpdate(COMM_MAIN, commBlock.defaultBlockState());
        CommBaseStationBlockEntity commMain = (CommBaseStationBlockEntity) level.getBlockEntity(COMM_MAIN);
        checks.check("s9.comm.be_created_and_ratings",
                commMain != null && commMain.getMaxFe() == 16_000);
        checks.check("s9.comm.null_face_read_only",
                !QaPlatform.hasBlockFeCapability(level, COMM_MAIN, null)
                        || QaPlatform.blockFeReceive(level, COMM_MAIN, null, 1, false) == 0);
        boolean allSixFaces = true;
        for (Direction dir : Direction.values()) {
            if (!QaPlatform.hasBlockFeCapability(level, COMM_MAIN, dir)) {
                allSixFaces = false;
                break;
            }
        }
        int capFe = QaPlatform.blockFeCapacity(level, COMM_MAIN, Direction.UP);
        int simFe = QaPlatform.blockFeReceive(level, COMM_MAIN, Direction.UP, 500, true);
        double feAfterSim = commMain.getStoredFe();
        int commitFe1 = QaPlatform.blockFeReceive(level, COMM_MAIN, Direction.NORTH, 500, false);
        double feAfterCommit1 = commMain.getStoredFe();
        int commitFe2 = QaPlatform.blockFeReceive(level, COMM_MAIN, Direction.DOWN, 100, false);
        double feAfterCommit2 = commMain.getStoredFe();
        int extractedFe = QaPlatform.blockFeExtract(level, COMM_MAIN, Direction.UP, 128, false);
        level.removeBlock(COMM_MAIN, false);
        level.setBlockAndUpdate(COMM_MAIN, commBlock.defaultBlockState());
        commMain = (CommBaseStationBlockEntity) level.getBlockEntity(COMM_MAIN);
        FeFixture.set(commMain, 15_980);
        int capEdgeFe = QaPlatform.blockFeReceive(level, COMM_MAIN, Direction.EAST, 128, false);
        int fullFe = QaPlatform.blockFeReceive(level, COMM_MAIN, Direction.WEST, 128, false);
        checks.check("s9.comm.fe_capability_6face_lv_cap_and_conversion",
                allSixFaces
                        && capFe == 16_000
                        && simFe == 128
                        && Math.abs(feAfterSim) < 1e-6
                        && commitFe1 == 128
                        && Math.abs(feAfterCommit1 - 128.0) < 1e-6
                        && commitFe2 == 0
                        && Math.abs(feAfterCommit2 - 128.0) < 1e-6
                        && extractedFe == 0
                        && capEdgeFe == 20
                        && fullFe == 0
                        && Math.abs(commMain.getStoredFe() - 16_000.0) < 1e-6
                        && QaPlatform.blockFeStored(level, COMM_MAIN, Direction.UP) == 16_000,
                String.format("6faces=%s, cap=%d, sim=%d(fe=%.1f), c1=%d(fe=%.1f), c2=%d(fe=%.1f), edge=%d, full=%d",
                        allSixFaces, capFe, simFe, feAfterSim, commitFe1, feAfterCommit1, commitFe2, feAfterCommit2,
                        capEdgeFe, fullFe));

        // 4. Standby Drain Test Station Setup (6.0 FE -> ticks 1..3 online/ACTIVE, tick 4 offline/!ACTIVE)
        level.setBlockAndUpdate(COMM_DRAIN, commBlock.defaultBlockState());
        CommBaseStationBlockEntity commDrain = (CommBaseStationBlockEntity) level.getBlockEntity(COMM_DRAIN);
        FeFixture.set(commDrain, 24L);

        // 5. Operation Terminal Dual FE (EuItem adapter) + FE Item Capability + Binding Checks
        verifyOperationTerminalChargingAndBinding(level, player, checks);

        // 6. Place adjacency & remote-dispatch stations now so onLoad() registers them in StationRegistry
        level.setBlockAndUpdate(SMART_PORT_ADJ,
                QaChecks.block("trera:smart_port").defaultBlockState().setValue(SmartPortBlock.FACING, Direction.NORTH));
        level.setBlockAndUpdate(CARGO_ORIGIN_ADJ, QaChecks.block("trera:cargo_station").defaultBlockState());
        level.setBlockAndUpdate(NON_STATION_CHEST, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(COMM_SECOND, commBlock.defaultBlockState());
        level.setBlockAndUpdate(CARGO_TARGET, QaChecks.block("trera:cargo_station").defaultBlockState());
    }

    private void verifyRecipeCraft(
            ServerLevel level,
            FakePlayer crafter,
            Set<String> liveRecipes,
            QaChecks checks,
            String id,
            String[] pattern,
            Map<Character, String> key
    ) {
        checks.check("s9.recipe.present." + id, liveRecipes.contains(id), "present in RecipeManager");
        CraftingMenu menu = new CraftingMenu(301, crafter.getInventory(),
                ContainerLevelAccess.create(level, new BlockPos(116, 65, 6)));
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                char ch = pattern[r].charAt(c);
                if (ch != ' ') {
                    menu.getSlot(1 + r * 3 + c).set(new ItemStack(QaChecks.item(key.get(ch))));
                }
            }
        }
        menu.slotsChanged(menu.getSlot(1).container);
        ItemStack output = menu.getSlot(0).getItem();
        checks.check("s9.recipe.craft." + id,
                !output.isEmpty() && output.is(QaChecks.item(id)) && output.getCount() == 1,
                "crafted=" + output);
    }

    private void verifyOperationTerminalChargingAndBinding(ServerLevel level, FakePlayer player, QaChecks checks) {
        player.getInventory().clearContent();
        player.getInventory().setItem(0, new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get()));
        checks.check("s9.terminal.accepts_single_fe_without_tiers",
                QaPlatform.itemFeReceive(player, 0, 1, false) == 1
                        && OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)) == 1
                        && QaPlatform.itemFeExtract(player, 0, 1, false) == 0);

        // B. FE item capability verification (128 FE/t shared budget, 40,000 FE capacity, simulate/rollback)
        player.getInventory().clearContent();
        player.getInventory().setItem(0, new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get()));
        boolean hasCap = QaPlatform.hasItemFeCapability(player, 0);
        int feCap = QaPlatform.itemFeCapacity(player, 0);
        int feSim = QaPlatform.itemFeReceive(player, 0, 500, true);
        double feAfterSim = OperationTerminalItem.getStoredFe(player.getInventory().getItem(0));
        int feCommit1 = QaPlatform.itemFeReceive(player, 0, 500, false);
        double feAfterC1 = OperationTerminalItem.getStoredFe(player.getInventory().getItem(0));
        int feCommit2 = QaPlatform.itemFeReceive(player, 0, 24, false);
        double feAfterC2 = OperationTerminalItem.getStoredFe(player.getInventory().getItem(0));
        int feExtract = QaPlatform.itemFeExtract(player, 0, 128, false);
        player.getInventory().setItem(0, new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get()));
        OperationTerminalItem.setStoredFe(player.getInventory().getItem(0), 39980L);
        int feEdge = QaPlatform.itemFeReceive(player, 0, 128, false);
        int feFull = QaPlatform.itemFeReceive(player, 0, 128, false);
        int feFinalStored = QaPlatform.itemFeStored(player, 0);
        double feFinal = OperationTerminalItem.getStoredFe(player.getInventory().getItem(0));
        checks.check("s9.terminal.fe_shared_tick_budget_and_40000_max",
                hasCap
                        && feCap == 40_000
                        && feSim == 128
                        && Math.abs(feAfterSim) < 1e-6
                        && feCommit1 == 128
                        && Math.abs(feAfterC1 - 128.0) < 1e-6
                        && feCommit2 == 0
                        && Math.abs(feAfterC2 - 128.0) < 1e-6
                        && feExtract == 0
                        && feEdge == 20
                        && feFull == 0
                        && feFinalStored == 40_000
                        && Math.abs(feFinal - 40_000.0) < 1e-6,
                String.format("cap=%d, sim=%d(fe=%.1f), c1=%d(fe=%.1f), c2=%d(fe=%.1f), edge=%d, full=%d, stored=%d",
                        feCap, feSim, feAfterSim, feCommit1, feAfterC1, feCommit2, feAfterC2, feEdge, feFull, feFinalStored));

        // C. Binding, duplicate-bind rejection, unbinding & sneak-vs-normal CommBaseStation interaction
        ItemStack termBind = new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get());
        String dim = TreraNative.dimensionId(level);
        var r1 = OperationTerminalItem.bindCommStation(termBind, dim, COMM_MAIN);
        String tid = OperationTerminalItem.getTerminalId(termBind);
        var rDup = OperationTerminalItem.bindCommStation(termBind, dim, COMM_MAIN);
        var r2 = OperationTerminalItem.bindCommStation(termBind, dim, COMM_SECOND);
        boolean boundBoth = OperationTerminalItem.isBoundTo(termBind, dim, COMM_MAIN)
                && OperationTerminalItem.isBoundTo(termBind, dim, COMM_SECOND)
                && OperationTerminalItem.getBindings(termBind).size() == 2;
        boolean unbind1 = OperationTerminalItem.unbindCommStation(termBind, dim, COMM_MAIN);
        boolean unbindDup = OperationTerminalItem.unbindCommStation(termBind, dim, COMM_MAIN);
        boolean onlySecondLeft = !OperationTerminalItem.isBoundTo(termBind, dim, COMM_MAIN)
                && OperationTerminalItem.isBoundTo(termBind, dim, COMM_SECOND)
                && OperationTerminalItem.getBindings(termBind).size() == 1;

        // Exercise normal right-click = bind and sneak-right-click = unbind through interactWithCommStation
        player.setShiftKeyDown(false);
        OperationTerminalItem.interactWithCommStation(termBind, level, COMM_MAIN, player);
        boolean boundViaNormalClick = OperationTerminalItem.isBoundTo(termBind, dim, COMM_MAIN);
        player.setShiftKeyDown(true);
        OperationTerminalItem.interactWithCommStation(termBind, level, COMM_MAIN, player);
        boolean unboundViaSneakClick = !OperationTerminalItem.isBoundTo(termBind, dim, COMM_MAIN);
        player.setShiftKeyDown(false);

        checks.check("s9.terminal.bind_duplicate_reject_unbind_and_interactions",
                r1 == OperationTerminalItem.BindResult.BOUND
                        && !tid.isBlank()
                        && rDup == OperationTerminalItem.BindResult.ALREADY_BOUND
                        && r2 == OperationTerminalItem.BindResult.BOUND
                        && boundBoth
                        && unbind1 && !unbindDup && onlySecondLeft
                        && boundViaNormalClick && unboundViaSneakClick,
                "tid=" + tid + ", boundClick=" + boundViaNormalClick + ", unboundSneak=" + unboundViaSneakClick);
        player.getInventory().clearContent();
    }

    private void tickDrainAndRealEu(ServerLevel level, int tick, QaChecks checks) {
        int elapsed = tick - stageStartTick;
        CommBaseStationBlockEntity commDrain = (CommBaseStationBlockEntity) level.getBlockEntity(COMM_DRAIN);
        if (!drainTick1Checked && elapsed >= 1) {
            BlockState st = level.getBlockState(COMM_DRAIN);
            checks.check("s9.comm.standby_drain_tick1_2eu_and_active",
                    elapsed == 1
                            && commDrain != null
                            && Math.abs(commDrain.getStoredFe() - 16L) < 1e-6
                            && commDrain.isOnline()
                            && st.getValue(CommBaseStationBlock.ACTIVE),
                    "elapsed=" + elapsed + ", fe=" + (commDrain != null ? commDrain.getStoredFe() : -1)
                            + ", active=" + st.getValue(CommBaseStationBlock.ACTIVE));
            drainTick1Checked = true;
        }
        if (!drainTick3Checked && elapsed >= 3) {
            BlockState st = level.getBlockState(COMM_DRAIN);
            checks.check("s9.comm.standby_drain_tick3_reaches_zero_still_active",
                    elapsed == 3
                            && commDrain != null
                            && Math.abs(commDrain.getStoredFe()) < 1e-6
                            && commDrain.isOnline()
                            && st.getValue(CommBaseStationBlock.ACTIVE),
                    "elapsed=" + elapsed + ", fe=" + (commDrain != null ? commDrain.getStoredFe() : -1)
                            + ", active=" + st.getValue(CommBaseStationBlock.ACTIVE));
            drainTick3Checked = true;
        }
        if (!drainTick4Checked && elapsed >= 4) {
            BlockState st = level.getBlockState(COMM_DRAIN);
            checks.check("s9.comm.standby_drain_tick4_offline_and_inactive",
                    elapsed == 4
                            && commDrain != null
                            && Math.abs(commDrain.getStoredFe()) < 1e-6
                            && !commDrain.isOnline()
                            && !st.getValue(CommBaseStationBlock.ACTIVE),
                    "elapsed=" + elapsed + ", fe=" + (commDrain != null ? commDrain.getStoredFe() : -1)
                            + ", online=" + (commDrain != null && commDrain.isOnline())
                            + ", active=" + st.getValue(CommBaseStationBlock.ACTIVE));
            drainTick4Checked = true;
        }

        if (elapsed < 35) {
            return;
        }

        // Verify real Machinera Generator FE flowed through insulated copper cable into COMM_A!
        CommBaseStationBlockEntity commA = (CommBaseStationBlockEntity) level.getBlockEntity(COMM_A);
        BlockState commAState = level.getBlockState(COMM_A);
        checks.check("s9.comm.real_mhera_generator_eu_flow",
                commA != null
                        && commA.getStoredFe() > 200L
                        && commA.isOnline()
                        && commAState.getValue(CommBaseStationBlock.ACTIVE),
                "commAEu=" + (commA != null ? commA.getStoredFe() : -1)
                        + ", active=" + commAState.getValue(CommBaseStationBlock.ACTIVE));

        // Now run Adjacency, Deduplication, Remote Read-Only Menus, 100 FE Dispatch & Live Disconnect!
        runAdjacencyRemoteMenuDispatchAndDisconnectChecks(level, tick, checks);
    }

    private void runAdjacencyRemoteMenuDispatchAndDisconnectChecks(ServerLevel level, int tick, QaChecks checks) {
        FakePlayer player = FakePlayerFactory.getMinecraft(level);
        String dim = TreraNative.dimensionId(level);

        CommBaseStationBlockEntity commMain = (CommBaseStationBlockEntity) level.getBlockEntity(COMM_MAIN);
        CommBaseStationBlockEntity commSecond = (CommBaseStationBlockEntity) level.getBlockEntity(COMM_SECOND);
        SmartPortBlockEntity smartPort = (SmartPortBlockEntity) level.getBlockEntity(SMART_PORT_ADJ);
        CargoStationBlockEntity cargoOrigin = (CargoStationBlockEntity) level.getBlockEntity(CARGO_ORIGIN_ADJ);
        CargoStationBlockEntity cargoTarget = (CargoStationBlockEntity) level.getBlockEntity(CARGO_TARGET);

        smartPort.setStationName("S9-RemotePort");
        cargoOrigin.setStationName("S9-RemoteCargo");
        cargoTarget.setStationName("S9-RemoteTarget");

        // 1. Verify 6-face adjacency (horizontal EAST + vertical UP, ignoring WEST chest)
        List<TerminalTargetResolver.AdjacentStationInfo> adjMain = commMain.findAdjacentStations(level);
        boolean foundPort = adjMain.stream().anyMatch(i ->
                i.type() == StationType.SMART_PORT
                        && i.pos().equals(LogisticsSavedData.toPos3i(SMART_PORT_ADJ))
                        && "S9-RemotePort".equals(i.customName()));
        boolean foundCargo = adjMain.stream().anyMatch(i ->
                i.type() == StationType.CARGO_STATION
                        && i.pos().equals(LogisticsSavedData.toPos3i(CARGO_ORIGIN_ADJ))
                        && "S9-RemoteCargo".equals(i.customName()));
        checks.check("s9.comm.adjacency_6face_horizontal_and_vertical",
                adjMain.size() == 2 && foundPort && foundCargo,
                "count=" + adjMain.size() + ", adj=" + adjMain);

        // 2. Verify deduplication when 2 Comm Base Stations touch the same SmartPort
        FeFixture.set(commMain, 0L); // UNPOWERED
        FeFixture.set(commSecond, 8000L); // ONLINE
        List<CommBinding> twoBindings = List.of(
                new CommBinding(dim, LogisticsSavedData.toPos3i(COMM_MAIN)),
                new CommBinding(dim, LogisticsSavedData.toPos3i(COMM_SECOND))
        );
        TerminalTargetResolver.CommProbe liveProbe = binding -> {
            BlockPos p = LogisticsSavedData.toBlockPos(binding.pos());
            if (!(level.getBlockEntity(p) instanceof CommBaseStationBlockEntity c) || c.isRemoved()) {
                return TerminalTargetResolver.CommProbeResult.missing();
            }
            return TerminalTargetResolver.CommProbeResult.present(c.isOnline(), c.findAdjacentStations(level));
        };
        BlockPos3i playerPos3i = new BlockPos3i(128, 64, 60);
        List<TerminalTargetEntry> resolvedPrefOnline =
                TerminalTargetResolver.resolve(dim, playerPos3i, twoBindings, liveProbe);
        long portRows1 = resolvedPrefOnline.stream()
                .filter(e -> e.hasStation() && e.stationPos().equals(LogisticsSavedData.toPos3i(SMART_PORT_ADJ)))
                .count();
        TerminalTargetEntry portRowOnline = resolvedPrefOnline.stream()
                .filter(e -> e.hasStation() && e.stationPos().equals(LogisticsSavedData.toPos3i(SMART_PORT_ADJ)))
                .findFirst().orElse(null);

        // Now power both -> tie breaks to earliest binding (COMM_MAIN)!
        FeFixture.set(commMain, 8000L);
        List<TerminalTargetEntry> resolvedBothOnline =
                TerminalTargetResolver.resolve(dim, playerPos3i, twoBindings, liveProbe);
        TerminalTargetEntry portRowTie = resolvedBothOnline.stream()
                .filter(e -> e.hasStation() && e.stationPos().equals(LogisticsSavedData.toPos3i(SMART_PORT_ADJ)))
                .findFirst().orElse(null);

        // Also check cross-dimension binding never invokes probe
        AtomicInteger crossDimProbes = new AtomicInteger();
        List<TerminalTargetEntry> crossDimResolved = TerminalTargetResolver.resolve(
                dim,
                playerPos3i,
                List.of(new CommBinding("minecraft:the_nether", new BlockPos3i(10, 64, 10))),
                b -> {
                    crossDimProbes.incrementAndGet();
                    return TerminalTargetResolver.CommProbeResult.missing();
                }
        );

        checks.check("s9.resolver.dedup_shared_station_prefers_online_and_order",
                resolvedPrefOnline.size() == 2
                        && portRows1 == 1
                        && portRowOnline != null
                        && portRowOnline.status() == CommStationStatus.ONLINE
                        && portRowOnline.commPos().equals(LogisticsSavedData.toPos3i(COMM_SECOND))
                        && resolvedBothOnline.size() == 2
                        && portRowTie != null
                        && portRowTie.status() == CommStationStatus.ONLINE
                        && portRowTie.commPos().equals(LogisticsSavedData.toPos3i(COMM_MAIN))
                        && crossDimProbes.get() == 0
                        && crossDimResolved.size() == 1
                        && crossDimResolved.get(0).status() == CommStationStatus.WRONG_DIMENSION
                        && crossDimResolved.get(0).distance() == -1,
                "prefOnline=" + resolvedPrefOnline + ", tie=" + portRowTie);

        // 3. Remote Read-Only Station Menu Protection (SmartPortMenu & CargoStationMenu)
        player.setPos(128.5, 64.0, 60.5); // > 40 blocks away (outside local 8-block radius!)
        player.getInventory().clearContent();
        ItemStack terminal = new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get());
        OperationTerminalItem.bindCommStation(terminal, dim, COMM_MAIN);
        OperationTerminalItem.bindCommStation(terminal, dim, COMM_SECOND);
        String terminalId = OperationTerminalItem.ensureTerminalId(terminal);
        player.getInventory().setItem(0, terminal);
        player.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 16));
        player.getInventory().setItem(10, new ItemStack(Items.DIAMOND, 4));

        // Seed station slots
        smartPort.setItem(0, new ItemStack(Items.DIAMOND, 16));
        smartPort.setItem(SmartPortBlockEntity.STORAGE_START, new ItemStack(Items.EMERALD, 12));
        smartPort.setItem(SmartPortBlockEntity.BATTERY_SLOT,
                new ItemStack(QaChecks.item(LogisticsConstants.SINGLE_USE_BATTERY_ID), 2));
        cargoOrigin.setItem(0, new ItemStack(Items.GOLD_INGOT, 8));
        cargoOrigin.setItem(CargoStationBlockEntity.STORAGE_START, new ItemStack(Items.LAPIS_LAZULI, 10));
        cargoOrigin.setItem(CargoStationBlockEntity.RF_CHIP_SLOT,
                new ItemStack(QaChecks.item(LogisticsConstants.RF_CHIP_1_ID), 1));
        cargoOrigin.setItem(CargoStationBlockEntity.DRONE_BAY_START,
                new ItemStack(QaChecks.item(LogisticsConstants.TRANSPORT_DRONE_ID), 1));

        SmartPortMenu remotePortMenu = new SmartPortMenu(401, player.getInventory(), smartPort, COMM_MAIN, terminalId);
        CargoStationMenu remoteCargoMenu =
                new CargoStationMenu(402, player.getInventory(), cargoOrigin, COMM_MAIN, terminalId);

        checks.check("s9.remote_menu.open_and_still_valid_beyond_local_range",
                remotePortMenu.isRemoteMode()
                        && remoteCargoMenu.isRemoteMode()
                        && remotePortMenu.stillValid(player)
                        && remoteCargoMenu.stillValid(player)
                        && !smartPort.stillValid(player),
                "portValid=" + remotePortMenu.stillValid(player)
                        + ", cargoValid=" + remoteCargoMenu.stillValid(player)
                        + ", localValid=" + smartPort.stillValid(player));

        verifyStrictReadOnlyMenu("smart_port", remotePortMenu, SmartPortMenu.MACHINE_SLOTS,
                smartPort, Items.DIAMOND, 16, Items.EMERALD, 12, player, checks);
        verifyStrictReadOnlyMenu("cargo_station", remoteCargoMenu, CargoStationMenu.MACHINE_SLOTS,
                cargoOrigin, Items.GOLD_INGOT, 8, Items.LAPIS_LAZULI, 10, player, checks);

        // 4. Remote Control Actions at 0 FE + 100 FE Dispatch Energy Deduction
        OperationTerminalItem.setStoredFe(player.getInventory().getItem(0), 0L);
        cargoOrigin.setStationName("S9-RemoteRenamed");
        cargoOrigin.setAutoReturn(true);
        cargoOrigin.setAutoReturn(false);
        cargoOrigin.setEnergyPriority(EnergyPriority.BATTERY_FIRST);
        cargoOrigin.setEnergyPriority(EnergyPriority.FE_FIRST);
        checks.check("s9.remote.config_allowed_at_0eu",
                remoteCargoMenu.stillValid(player)
                        && "S9-RemoteRenamed".equals(cargoOrigin.getStationName())
                        && Math.abs(OperationTerminalItem.getStoredFe(player.getInventory().getItem(0))) < 1e-6);

        FeFixture.add(cargoOrigin, 20000L);
        cargoOrigin.setTargetPos(CARGO_TARGET);

        // Case A: Terminal FE = 50 (< 100 FE) -> rejected with TERMINAL_INSUFFICIENT_ENERGY, 0 deducted, no launch!
        OperationTerminalItem.setStoredFe(player.getInventory().getItem(0), 200L);
        invokeRemoteManualDispatch(player, level, cargoOrigin, remoteCargoMenu);
        boolean anyLaunchedA = findDroneTransitFrom(level, CARGO_ORIGIN_ADJ) != null;
        checks.check("s9.remote.dispatch_blocked_under_100eu",
                !anyLaunchedA
                        && cargoOrigin.countReadyDrones() == 1
                        && DispatchFailure.TERMINAL_INSUFFICIENT_ENERGY.translationKey().equals(cargoOrigin.getStatusKey())
                        && Math.abs(OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)) - 200L) < 1e-6,
                "status=" + cargoOrigin.getStatusKey()
                        + ", termEu=" + OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)));

        // Case B: Terminal FE = 1,000 FE + failing dispatch (no target) -> 0 FE deducted!
        OperationTerminalItem.setStoredFe(player.getInventory().getItem(0), 4000L);
        cargoOrigin.setTargetPos(null);
        invokeRemoteManualDispatch(player, level, cargoOrigin, remoteCargoMenu);
        boolean anyLaunchedB = findDroneTransitFrom(level, CARGO_ORIGIN_ADJ) != null;
        checks.check("s9.remote.dispatch_failure_deducts_zero_eu",
                !anyLaunchedB
                        && cargoOrigin.countReadyDrones() == 1
                        && DispatchFailure.NO_TARGET.translationKey().equals(cargoOrigin.getStatusKey())
                        && Math.abs(OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)) - 4000L) < 1e-6,
                "status=" + cargoOrigin.getStatusKey()
                        + ", termEu=" + OperationTerminalItem.getStoredFe(player.getInventory().getItem(0)));

        // Case C: Terminal FE = 1,000 FE + valid dispatch -> SUCCEEDS & deducts EXACTLY 100 FE (1,000 -> 900 FE)!
        cargoOrigin.setTargetPos(CARGO_TARGET);
        invokeRemoteManualDispatch(player, level, cargoOrigin, remoteCargoMenu);
        remoteDroneTransitId = findDroneTransitFrom(level, CARGO_ORIGIN_ADJ);
        double feAfterSuccess = OperationTerminalItem.getStoredFe(player.getInventory().getItem(0));
        checks.check("s9.remote.dispatch_success_deducts_exact_100eu",
                remoteDroneTransitId != null
                        && cargoOrigin.countReadyDrones() == 0
                        && Math.abs(feAfterSuccess - 3600L) < 1e-6,
                "transitId=" + remoteDroneTransitId + ", status=" + cargoOrigin.getStatusKey()
                        + ", termEu=" + feAfterSuccess);

        // 5. Live Disconnect Protection
        // 5a: Removing terminal from player inventory -> immediately stillValid == false!
        SmartPortMenu liveMenu1 = new SmartPortMenu(403, player.getInventory(), smartPort, COMM_MAIN, terminalId);
        boolean validBeforeDrop = liveMenu1.stillValid(player);
        ItemStack removedTerm = player.getInventory().getItem(0).copy();
        player.getInventory().setItem(0, ItemStack.EMPTY);
        boolean invalidAfterDrop = !liveMenu1.stillValid(player);
        player.getInventory().setItem(0, removedTerm);
        checks.check("s9.disconnect.removing_terminal_closes_remote_menu",
                validBeforeDrop && invalidAfterDrop,
                "before=" + validBeforeDrop + ", invalidAfter=" + invalidAfterDrop);

        // 5b: Draining Comm Base Station FE to 0 -> immediately stillValid == false!
        SmartPortMenu liveMenu2 = new SmartPortMenu(404, player.getInventory(), smartPort, COMM_MAIN, terminalId);
        boolean validBeforeDrain = liveMenu2.stillValid(player);
        FeFixture.set(commMain, 0L);
        boolean invalidAfterDrain = !liveMenu2.stillValid(player);
        FeFixture.set(commMain, 8000L);
        checks.check("s9.disconnect.draining_comm_eu_closes_remote_menu",
                validBeforeDrain && invalidAfterDrain,
                "before=" + validBeforeDrain + ", invalidAfter=" + invalidAfterDrain);

        // 5c: Breaking Comm Base Station -> immediately stillValid == false!
        SmartPortMenu liveMenu3 = new SmartPortMenu(405, player.getInventory(), smartPort, COMM_MAIN, terminalId);
        boolean validBeforeBreak = liveMenu3.stillValid(player);
        level.setBlockAndUpdate(COMM_MAIN, Blocks.AIR.defaultBlockState());
        boolean invalidAfterBreak = !liveMenu3.stillValid(player);
        checks.check("s9.disconnect.breaking_comm_closes_remote_menu",
                validBeforeBreak && invalidAfterBreak,
                "before=" + validBeforeBreak + ", invalidAfter=" + invalidAfterBreak);

        // 5d: Non-adjacent station rejected immediately!
        CargoStationMenu nonAdjMenu =
                new CargoStationMenu(406, player.getInventory(), cargoTarget, COMM_SECOND, terminalId);
        checks.check("s9.disconnect.non_adjacent_station_rejected", !nonAdjMenu.stillValid(player));

        player.getInventory().clearContent();
        stage = Stage.WAIT_REMOTE_DRONE_ARRIVAL;
        stageStartTick = tick;
    }

    private void verifyStrictReadOnlyMenu(
            String label,
            AbstractLogisticsStationMenu menu,
            int machineSlots,
            AbstractLogisticsStationBlockEntity station,
            net.minecraft.world.item.Item outboundItem,
            int outboundCount,
            net.minecraft.world.item.Item storageItem,
            int storageCount,
            FakePlayer player,
            QaChecks checks
    ) {
        ItemStack probeStack = new ItemStack(Items.COBBLESTONE, 1);
        boolean allSlotsLocked = true;
        for (int i = 0; i < machineSlots; i++) {
            var slot = menu.getSlot(i);
            if (slot.mayPlace(probeStack)
                    || slot.mayPickup(player)
                    || slot.allowModification(player)
                    || menu.canDragTo(slot)) {
                allSlotsLocked = false;
                break;
            }
        }

        // quickMoveStack from machine Outbound(0), machine Storage(27), and player inv(machineSlots)
        ItemStack qmOut = menu.quickMoveStack(player, 0);
        ItemStack qmSto = menu.quickMoveStack(player, AbstractLogisticsStationBlockEntity.STORAGE_START);
        ItemStack qmPlr = menu.quickMoveStack(player, machineSlots);

        // clicked: PICKUP from machine slot 0
        menu.setCarried(ItemStack.EMPTY);
        QaPlatform.clickMenuPickup(menu, 0, 0, player);
        boolean cursorStillEmpty = menu.getCarried().isEmpty();

        // clicked: PICKUP placing into empty machine slot 1
        menu.setCarried(new ItemStack(Items.IRON_INGOT, 8));
        QaPlatform.clickMenuPickup(menu, 1, 0, player);
        boolean slot1StillEmpty = station.getItem(1).isEmpty()
                && menu.getCarried().is(Items.IRON_INGOT) && menu.getCarried().getCount() == 8;

        // clicked: PICKUP_ALL with matching outbound item on cursor from a player slot
        menu.setCarried(new ItemStack(outboundItem, 1));
        QaPlatform.clickMenuPickupAll(menu, machineSlots + 1, 0, player);
        boolean pickupAllBlocked = station.getItem(0).is(outboundItem)
                && station.getItem(0).getCount() == outboundCount;

        // clicked: QUICK_MOVE, SWAP, THROW against machine slot 0 and player slot
        menu.setCarried(ItemStack.EMPTY);
        QaPlatform.clickMenuQuickMove(menu, 0, 0, player);
        QaPlatform.clickMenuQuickMove(menu, machineSlots, 0, player);
        QaPlatform.clickMenuSwap(menu, 0, 1, player);
        QaPlatform.clickMenuThrow(menu, 0, 0, player);
        menu.setCarried(ItemStack.EMPTY);

        boolean inventoryUntouched = station.getItem(0).is(outboundItem)
                && station.getItem(0).getCount() == outboundCount
                && station.getItem(AbstractLogisticsStationBlockEntity.STORAGE_START).is(storageItem)
                && station.getItem(AbstractLogisticsStationBlockEntity.STORAGE_START).getCount() == storageCount
                && player.getInventory().getItem(9).is(Items.COBBLESTONE)
                && player.getInventory().getItem(9).getCount() == 16;

        checks.check("s9.readonly." + label + "_strict_slot_and_click_protection",
                allSlotsLocked
                        && qmOut.isEmpty() && qmSto.isEmpty() && qmPlr.isEmpty()
                        && cursorStillEmpty && slot1StillEmpty && pickupAllBlocked
                        && inventoryUntouched,
                String.format("locked=%s, qm=%s/%s/%s, pickup=%s, place=%s, pickupAll=%s, untouched=%s",
                        allSlotsLocked, qmOut.isEmpty(), qmSto.isEmpty(), qmPlr.isEmpty(),
                        cursorStillEmpty, slot1StillEmpty, pickupAllBlocked, inventoryUntouched));
    }

    private void tickWaitRemoteDroneArrival(ServerLevel level, int tick, QaChecks checks) {
        if (tick - stageStartTick > 250) {
            throw new AssertionError("Timeout waiting for Suite 9 remote-dispatched drone delivery");
        }
        var engine = LogisticsLevelManager.getData(level).engine();
        if (engine.getTransit(remoteDroneTransitId).isPresent()) {
            return;
        }
        CargoStationBlockEntity cargoTarget = (CargoStationBlockEntity) level.getBlockEntity(CARGO_TARGET);
        Map<String, Integer> storage = QaChecks.countStorageItems(cargoTarget);
        checks.check("s9.remote.dispatched_drone_delivered_cargo_to_target_storage",
                storage.getOrDefault("minecraft:gold_ingot", 0) == 8
                        && QaChecks.countOutboundItems(cargoTarget).isEmpty()
                        && cargoTarget.countReadyDrones() == 1,
                "targetStorage=" + storage + ", readyDrones=" + cargoTarget.countReadyDrones());

        // Cleanup Suite 9 blocks & unforce chunks
        for (BlockPos pos : List.of(
                GEN_A, CABLE_A, COMM_A, GEN_B, CABLE_B, COMM_B,
                COMM_DRAIN, COMM_MAIN, SMART_PORT_ADJ, CARGO_ORIGIN_ADJ,
                NON_STATION_CHEST, COMM_SECOND, CARGO_TARGET)) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        QaChecks.setChunkRangeForced(level, 7, 9, 0, 2, false);
        stage = Stage.DONE;
    }

    private static UUID findDroneTransitFrom(ServerLevel level, BlockPos origin) {
        return LogisticsLevelManager.getData(level).engine().activeTransits().stream()
                .filter(t -> t.vehicleKind().isDrone()
                        && t.originPos().x() == origin.getX()
                        && t.originPos().y() == origin.getY()
                        && t.originPos().z() == origin.getZ())
                .map(t -> t.id())
                .findFirst()
                .orElse(null);
    }

    private static void invokeRemoteManualDispatch(
            ServerPlayer player,
            ServerLevel level,
            AbstractLogisticsStationBlockEntity station,
            AbstractLogisticsStationMenu remoteMenu
    ) {
        try {
            Method m = TreraNetwork.class.getDeclaredMethod(
                    "handleRemoteManualDispatch",
                    ServerPlayer.class,
                    ServerLevel.class,
                    AbstractLogisticsStationBlockEntity.class,
                    AbstractLogisticsStationMenu.class
            );
            m.setAccessible(true);
            m.invoke(null, player, level, station, remoteMenu);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not invoke TreraNetwork.handleRemoteManualDispatch", e);
        }
    }
}
