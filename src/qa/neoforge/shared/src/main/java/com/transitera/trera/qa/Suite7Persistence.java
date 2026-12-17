package com.transitera.trera.qa;

import com.transitera.trera.TreraRegistries;
import com.transitera.trera.block.CommBaseStationBlock;
import com.transitera.trera.block.SmartPortBlock;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.blockentity.SmartPortBlockEntity;
import com.transitera.trera.core.CommBinding;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.TransitPhase;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.item.OperationTerminalItem;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.world.LogisticsLevelManager;
import com.transitera.trera.world.LogisticsSavedData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * Suite 7: Cold-Restart & NBT Persistence Verification.
 * - Write phase:
 *   1. Launches a fresh Persistence Boat (carrying 20 DIAMOND_BLOCK) and Persistence Drone
 *      (carrying 28 EMERALD_BLOCK), ticks 15 ticks so both are genuinely mid-flight.
 *   2. Verifies direct in-memory {@code LogisticsSavedData.saveToTag -> loadFromTag} NBT round-trip.
 *   3. Persists expected mid-flight transit IDs and coordinates to {@code cold-restart-state.properties}
 *      so the server halts and restarts in a brand-new JVM process.
 * - Read phase (cold restart):
 *   1. Verifies both stations, both active mid-flight transits, their mid-flight positions, and
 *      their serialized cargo holds survived full server save + cold restart intact.
 *   2. Ticks until both mid-flight vehicles finish delivery and verifies 100% cargo arrival & docking.
 */
public final class Suite7Persistence {

    private static final Path STATE_FILE = Path.of("cold-restart-state.properties");
    private static final int WATER_Y = 63;

    private static final BlockPos PERSIST_PORT_A = new BlockPos(10, WATER_Y, -56);
    private static final BlockPos PERSIST_PORT_B = new BlockPos(50, WATER_Y, -56);
    private static final BlockPos PERSIST_PORT_B_CHEST = PERSIST_PORT_B.east();

    private static final BlockPos PERSIST_AIR_A = new BlockPos(10, 64, -48);
    private static final BlockPos PERSIST_AIR_B = new BlockPos(50, 64, -48);
    private static final BlockPos PERSIST_AIR_B_CHEST = PERSIST_AIR_B.east();

    private static final BlockPos PERSIST_COMM_STATION = new BlockPos(10, 64, -44);
    private static final BlockPos PERSIST_TERMINAL_CHEST = new BlockPos(12, 64, -44);
    private static final long EXPECTED_COMM_FE = 12800L;
    private static final long EXPECTED_TERMINAL_FE = 17286L;

    private boolean writeForced = false;
    private int writeForceTick = 0;
    private boolean writePlaced = false;
    private int writePlacedTick = 0;
    private boolean writeLaunched = false;
    private int writeLaunchTick = 0;
    private UUID boatId;
    private UUID droneId;
    private UUID riftId;
    private boolean sawRiftLanding;

    private static ServerLevel nether(ServerLevel level) {
        return level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
    }

    private int readStartTick = -1;
    private boolean readDone = false;

    private static ItemStack addonDrone() {
        com.transitera.trera.api.TransiteraApi.vehicles().register(
                com.transitera.trera.api.catalog.VehicleSpec.builder("qa:hauler", "minecraft:wooden_hoe",
                        "trera:cargo_station").airborne(true).baseSpeed(0.80).cargoSlots(24).energyMultiplier(3).build());
        var stack = new ItemStack(Items.WOODEN_HOE);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Hauler #71"));
        return stack;
    }

    /** Runs write-phase setup + mid-flight launch + NBT round-trip + state dump before server halt. */
    public boolean tickWrite(ServerLevel level, int tick, QaChecks checks) {
        if (!writeForced) {
            QaChecks.setChunkRangeForced(level, 0, 4, -4, -3, true);
            writeForced = true;
            writeForceTick = tick;
            return false;
        }
        if (!writePlaced) {
            boolean chunksReady = TreraNative.isChunkEntityTicking(nether(level), 0, -3)
                    && TreraNative.isChunkEntityTicking(level, PERSIST_PORT_A.getX() >> 4, PERSIST_PORT_A.getZ() >> 4)
                    && TreraNative.isChunkEntityTicking(level, PERSIST_PORT_B.getX() >> 4, PERSIST_PORT_B.getZ() >> 4)
                    && TreraNative.isChunkEntityTicking(level, PERSIST_AIR_A.getX() >> 4, PERSIST_AIR_A.getZ() >> 4)
                    && TreraNative.isChunkEntityTicking(level, PERSIST_AIR_B.getX() >> 4, PERSIST_AIR_B.getZ() >> 4);
            if (!chunksReady) {
                if (tick - writeForceTick > 500) {
                    throw new AssertionError("Timeout waiting for Suite 7 chunks, Nether ticking="
                            + TreraNative.isChunkEntityTicking(nether(level), 0, -3));
                }
                return false;
            }
            EnergyStationChecks.write(level);
            QaChecks.buildCanal(level, 11, 49, -56, -56, WATER_Y);

            level.setBlockAndUpdate(PERSIST_PORT_A,
                    QaChecks.block("trera:smart_port").defaultBlockState().setValue(SmartPortBlock.FACING, Direction.EAST));
            level.setBlockAndUpdate(PERSIST_PORT_B,
                    QaChecks.block("trera:smart_port").defaultBlockState().setValue(SmartPortBlock.FACING, Direction.WEST));
            level.setBlockAndUpdate(PERSIST_PORT_B_CHEST, Blocks.CHEST.defaultBlockState());

            var stBlock = QaChecks.block("trera:cargo_station").defaultBlockState();
            level.setBlockAndUpdate(PERSIST_AIR_A, stBlock);
            nether(level).setBlockAndUpdate(PERSIST_AIR_A, stBlock);
            level.setBlockAndUpdate(PERSIST_AIR_B, stBlock);
            level.setBlockAndUpdate(PERSIST_AIR_B_CHEST, Blocks.CHEST.defaultBlockState());

            writePlaced = true;
            writePlacedTick = tick;
            return false;
        }
        if (!writeLaunched) {
            if (tick - writePlacedTick < 2) {
                return false;
            }
            SmartPortBlockEntity portA = (SmartPortBlockEntity) level.getBlockEntity(PERSIST_PORT_A);
            SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(PERSIST_PORT_B);
            portA.setStationName("Persist Port A");
            portB.setStationName("Persist Port B");
            portA.refreshWaterBerth(level);
            portB.refreshWaterBerth(level);

            var player = FakePlayerFactory.getMinecraft(level);
            checks.check("s7.write.boat_docked",
                    portA.spawnAndDockBoat(level, player, new ItemStack(TreraRegistries.ELECTRIC_CARGO_BOAT_ITEM.get())));
            portA.setTargetPos(PERSIST_PORT_B);
            portA.setAutoReturn(false);
            portA.setEnergyPriority(EnergyPriority.FE_FIRST);
            FeFixture.add(portA, 20000L);
            for (int i = 0; i < 4; i++) {
                portA.setItem(i, new ItemStack(Items.DIAMOND_BLOCK, 5)); // 20 total in Outbound
            }
            // Place sentinel stack in Port A Storage (27) to prove boat NEVER ships Storage AND Storage persists across cold restart
            portA.setItem(SmartPortBlockEntity.STORAGE_START, new ItemStack(Items.NETHERITE_BLOCK, 3));

            CargoStationBlockEntity airA = (CargoStationBlockEntity) level.getBlockEntity(PERSIST_AIR_A);
            CargoStationBlockEntity airB = (CargoStationBlockEntity) level.getBlockEntity(PERSIST_AIR_B);
            airA.setStationName("Persist Air A");
            airB.setStationName("Persist Air B");
            airA.setItem(CargoStationBlockEntity.RF_CHIP_SLOT,
                    new ItemStack(QaChecks.item(LogisticsConstants.RF_CHIP_1_ID), 1));
            airA.setItem(CargoStationBlockEntity.DRONE_BAY_START, addonDrone());
            airA.setTargetPos(PERSIST_AIR_B);
            airA.setAutoReturn(false);
            airA.setEnergyPriority(EnergyPriority.FE_FIRST);
            FeFixture.add(airA, 20000L);
            for (int i = 0; i < 4; i++) {
                airA.setItem(i, new ItemStack(Items.EMERALD_BLOCK, 7)); // 28 total
            }

            var bRes = portA.tryDispatch(level, true);
            var dRes = airA.tryDispatch(level, true);
            checks.check("s7.write.midflight_vehicles_launched",
                    bRes.isSuccess() && dRes.isSuccess(),
                    "boatFail=" + bRes.failure() + ", droneFail=" + dRes.failure());
            boatId = bRes.transit().id();
            droneId = dRes.transit().id();
            checks.check("s7.addon.price_and_identity", dRes.payment().feToSpend() == 9600
                    && "qa:hauler".equals(dRes.transit().vehicleId()));
            // Identical XYZ in different worlds must not be rejected as a self-dispatch.
            ServerLevel other = nether(level);
            CargoStationBlockEntity target = (CargoStationBlockEntity) other.getBlockEntity(PERSIST_AIR_A);
            FeFixture.set(target, 57_000L);
            FeFixture.set(airA, 57_000L);
            airA.setItem(CargoStationBlockEntity.UPGRADE_START, new ItemStack(TreraRegistries.DIMENSION_RIFT_UPGRADE_ITEM.get()));
            airA.setItem(CargoStationBlockEntity.DRONE_BAY_START + 1, new ItemStack(TreraRegistries.TRANSPORT_DRONE_ITEM.get()));
            airA.setItem(0, new ItemStack(Items.AMETHYST_SHARD, 17));
            airA.setAutoReturn(true);
            airA.setTargetPos(null);
            airA.cycleTarget(level, -1);
            var selected = airA.buildSyncPayload(level).selectedTargetInfo();
            checks.check("s7.rift.target_selector", selected != null && selected.pos().equals(PERSIST_AIR_A)
                    && selected.dimension().equals(TreraNative.dimensionId(other)) && selected.reachableFlag());
            var rift = airA.tryDispatch(level, true);
            checks.check("s7.rift.dispatch_once", rift.isSuccess() && airA.getStoredFe() == 1000
                    && target.getStoredFe() == 57_000 && airA.countReadyDrones() == 0);
            riftId = rift.transit().id();
            writeLaunched = true;
            writeLaunchTick = tick;
            return false;
        }

        if (tick - writeLaunchTick < 15) {
            return false;
        }

        LogisticsSavedData liveData = LogisticsLevelManager.getData(level);
        TransitRecord boat = liveData.engine().getTransit(boatId).orElseThrow();
        TransitRecord drone = liveData.engine().getTransit(droneId).orElseThrow();
        checks.check("s7.write.vehicles_genuinely_midflight",
                boat.phase() == TransitPhase.EN_ROUTE_OUTBOUND
                        && drone.phase() == TransitPhase.EN_ROUTE_OUTBOUND
                        && boat.currentPos().x() > 12.0 && boat.currentPos().x() < 48.0,
                String.format("boatX=%.2f, drone=(%.2f,%.2f)", boat.currentPos().x(),
                        drone.currentPos().x(), drone.currentPos().y()));

        // Direct in-memory NBT round-trip check
        CompoundTag savedTag = liveData.saveToTag(level.registryAccess());
        LogisticsSavedData reloaded = LogisticsSavedData.loadFromTag(
                savedTag, level.registryAccess(), TreraNative.dimensionId(level));
        TransitRecord rtBoat = reloaded.engine().getTransit(boatId).orElse(null);
        TransitRecord rtDrone = reloaded.engine().getTransit(droneId).orElse(null);
        int rtBoatDiamonds = reloaded.getCargo(boatId).stream()
                .filter(s -> s.is(Items.DIAMOND_BLOCK)).mapToInt(ItemStack::getCount).sum();
        int rtDroneEmeralds = reloaded.getCargo(droneId).stream()
                .filter(s -> s.is(Items.EMERALD_BLOCK)).mapToInt(ItemStack::getCount).sum();
        checks.check("s7.nbt.roundtrip_preserves_transits_cargo_stations",
                rtBoat != null && rtDrone != null
                        && rtBoat.phase() == TransitPhase.EN_ROUTE_OUTBOUND
                        && rtDrone.phase() == TransitPhase.EN_ROUTE_OUTBOUND
                        && rtBoatDiamonds == 20 && rtDroneEmeralds == 28
                        && reloaded.stationRegistry().get(LogisticsSavedData.toPos3i(PERSIST_PORT_A)).isPresent()
                        && reloaded.stationRegistry().get(LogisticsSavedData.toPos3i(PERSIST_AIR_B)).isPresent(),
                "rtDiamonds=" + rtBoatDiamonds + ", rtEmeralds=" + rtDroneEmeralds);

        // Place Comm Base Station & Operation Terminal inside a Chest right before server save & halt
        level.setBlockAndUpdate(PERSIST_COMM_STATION,
                QaChecks.block(LogisticsConstants.COMM_BASE_STATION_ID).defaultBlockState()
                        .setValue(CommBaseStationBlock.ACTIVE, true));
        CommBaseStationBlockEntity persistComm = (CommBaseStationBlockEntity) level.getBlockEntity(PERSIST_COMM_STATION);
        FeFixture.set(persistComm, EXPECTED_COMM_FE);

        level.setBlockAndUpdate(PERSIST_TERMINAL_CHEST, Blocks.CHEST.defaultBlockState());
        ChestBlockEntity termChest = (ChestBlockEntity) level.getBlockEntity(PERSIST_TERMINAL_CHEST);
        String dim = TreraNative.dimensionId(level);
        ItemStack persistTerm = new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get());
        OperationTerminalItem.setStoredFe(persistTerm, EXPECTED_TERMINAL_FE);
        OperationTerminalItem.bindCommStation(persistTerm, dim, PERSIST_COMM_STATION);
        OperationTerminalItem.bindCommStation(persistTerm, dim, PERSIST_PORT_A);
        String savedTermId = OperationTerminalItem.ensureTerminalId(persistTerm);
        termChest.setItem(0, persistTerm);
        termChest.setChanged();

        // Record expected state for cold-restart read phase!
        Properties state = new Properties();
        state.setProperty("boatId", boatId.toString());
        state.setProperty("droneId", droneId.toString());
        state.setProperty("riftId", riftId.toString());
        checks.check("s7.rift.physical_ascent", LogisticsLevelManager.findLiveEntity(level, riftId) != null
                && LogisticsLevelManager.findLiveEntity(nether(level), riftId) == null);
        state.setProperty("boatX", Double.toString(boat.currentPos().x()));
        state.setProperty("droneY", Double.toString(drone.currentPos().y()));
        state.setProperty("commEu", Double.toString(EXPECTED_COMM_FE));
        state.setProperty("terminalId", savedTermId);
        state.setProperty("terminalFe", Double.toString(EXPECTED_TERMINAL_FE));
        try (var w = Files.newBufferedWriter(STATE_FILE)) {
            state.store(w, "Transitera cold restart persistence baseline");
        } catch (IOException e) {
            throw new AssertionError("Failed writing cold-restart state file", e);
        }
        return true;
    }

    /** Runs cold-restart read-phase startup assertions immediately after world load. */
    public void startRead(ServerLevel level, QaChecks checks) throws IOException {
        addonDrone();
        QaChecks.setChunkRangeForced(level, 0, 4, -4, -3, true);
        Properties state = new Properties();
        try (var r = Files.newBufferedReader(STATE_FILE)) {
            state.load(r);
        }
        boatId = UUID.fromString(state.getProperty("boatId"));
        droneId = UUID.fromString(state.getProperty("droneId"));
        riftId = UUID.fromString(state.getProperty("riftId"));
        QaChecks.setChunkRangeForced(nether(level), 0, 0, -3, -3, true);
        var landing = LogisticsLevelManager.getData(nether(level));
        var flight = landing.engine().getTransit(riftId).orElseThrow();
        checks.check("s7.rift.restored", flight.isRiftAscent() && flight.segmentProgress() > 0
                && landing.getCargo(riftId).stream().mapToInt(ItemStack::getCount).sum() == 17
                && landing.stationRegistry().reservedBayFor(flight.targetPos(), riftId).isPresent()
                && LogisticsLevelManager.getData(level).engine().getTransit(riftId).isEmpty());
        double savedBoatX = Double.parseDouble(state.getProperty("boatX"));
        double savedDroneY = Double.parseDouble(state.getProperty("droneY"));
        double savedCommEu = Double.parseDouble(state.getProperty("commEu"));
        String savedTermId = state.getProperty("terminalId");
        double savedTermEu = Double.parseDouble(state.getProperty("terminalFe"));

        LogisticsSavedData data = LogisticsLevelManager.getData(level);
        TransitRecord boat = data.engine().getTransit(boatId).orElse(null);
        TransitRecord drone = data.engine().getTransit(droneId).orElse(null);
        int boatDiamonds = data.getCargo(boatId).stream()
                .filter(s -> s.is(Items.DIAMOND_BLOCK)).mapToInt(ItemStack::getCount).sum();
        int droneEmeralds = data.getCargo(droneId).stream()
                .filter(s -> s.is(Items.EMERALD_BLOCK)).mapToInt(ItemStack::getCount).sum();

        checks.check("s7.cold.stations_restored",
                data.stationRegistry().get(LogisticsSavedData.toPos3i(PERSIST_PORT_A)).isPresent()
                        && data.stationRegistry().get(LogisticsSavedData.toPos3i(PERSIST_PORT_B)).isPresent()
                        && data.stationRegistry().get(LogisticsSavedData.toPos3i(PERSIST_AIR_A)).isPresent()
                        && data.stationRegistry().get(LogisticsSavedData.toPos3i(PERSIST_AIR_B)).isPresent());
        checks.check("s7.cold.midflight_transits_restored_with_exact_cargo",
                boat != null && drone != null
                        && boat.phase() == TransitPhase.EN_ROUTE_OUTBOUND
                        && drone.phase() == TransitPhase.EN_ROUTE_OUTBOUND
                        && Math.abs(boat.currentPos().x() - savedBoatX) < 1.5
                        && Math.abs(drone.currentPos().y() - savedDroneY) < 2.0
                        && boatDiamonds == 20 && droneEmeralds == 28,
                String.format("boatX=%.2f(saved=%.2f), droneY=%.2f(saved=%.2f), cargo=%d/%d",
                        boat != null ? boat.currentPos().x() : -1, savedBoatX,
                        drone != null ? drone.currentPos().y() : -1, savedDroneY,
                        boatDiamonds, droneEmeralds));

        // Verify Comm Base Station FE + Operation Terminal bindings & FE survived cold restart intact!
        CommBaseStationBlockEntity reloadedComm =
                (CommBaseStationBlockEntity) level.getBlockEntity(PERSIST_COMM_STATION);
        checks.check("s7.cold.comm_base_station_eu_and_online_restored",
                reloadedComm != null
                        && Math.abs(reloadedComm.getStoredFe() - savedCommEu) < 1e-6
                        && reloadedComm.isOnline()
                        && level.getBlockState(PERSIST_COMM_STATION).getValue(CommBaseStationBlock.ACTIVE),
                "reloadedCommEu=" + (reloadedComm != null ? reloadedComm.getStoredFe() : -1));

        ChestBlockEntity reloadedChest = (ChestBlockEntity) level.getBlockEntity(PERSIST_TERMINAL_CHEST);
        ItemStack reloadedTerm = reloadedChest != null ? reloadedChest.getItem(0) : ItemStack.EMPTY;
        String dim = TreraNative.dimensionId(level);
        List<CommBinding> reloadedBindings = OperationTerminalItem.getBindings(reloadedTerm);
        checks.check("s7.cold.operation_terminal_id_eu_and_bindings_restored",
                !reloadedTerm.isEmpty()
                        && reloadedTerm.getItem() instanceof OperationTerminalItem
                        && savedTermId.equals(OperationTerminalItem.getTerminalId(reloadedTerm))
                        && Math.abs(OperationTerminalItem.getStoredFe(reloadedTerm) - savedTermEu) < 1e-6
                        && reloadedBindings.size() == 2
                        && OperationTerminalItem.isBoundTo(reloadedTerm, dim, PERSIST_COMM_STATION)
                        && OperationTerminalItem.isBoundTo(reloadedTerm, dim, PERSIST_PORT_A),
                "termId=" + OperationTerminalItem.getTerminalId(reloadedTerm)
                        + ", fe=" + OperationTerminalItem.getStoredFe(reloadedTerm)
                        + ", bindings=" + reloadedBindings.size());
    }

    /** Ticks read phase until restarted mid-flight boat and drone finish delivery. */
    public boolean tickRead(ServerLevel level, int tick, QaChecks checks) {
        if (readDone) {
            return true;
        }
        if (readStartTick < 0) {
            readStartTick = tick;
        }
        if (tick - readStartTick > 300) {
            throw new AssertionError("Timeout waiting for cold-restarted mid-flight transits to finish");
        }
        var engine = LogisticsLevelManager.getData(level).engine();
        ServerLevel other = nether(level);
        var arrival = LogisticsLevelManager.getData(other).engine().getTransit(riftId);
        if (arrival.isPresent() && !arrival.get().isRiftAscent()
                && LogisticsLevelManager.findLiveEntity(other, riftId) != null
                && LogisticsLevelManager.findLiveEntity(level, riftId) == null) {
            sawRiftLanding = true;
        }
        if (arrival.isPresent() || engine.getTransit(riftId).isPresent()
                || engine.getTransit(boatId).isPresent() || engine.getTransit(droneId).isPresent()) {
            return false;
        }

        SmartPortBlockEntity portA = (SmartPortBlockEntity) level.getBlockEntity(PERSIST_PORT_A);
        SmartPortBlockEntity portB = (SmartPortBlockEntity) level.getBlockEntity(PERSIST_PORT_B);
        CargoStationBlockEntity airB = (CargoStationBlockEntity) level.getBlockEntity(PERSIST_AIR_B);
        CargoStationBlockEntity home = (CargoStationBlockEntity) level.getBlockEntity(PERSIST_AIR_A);
        CargoStationBlockEntity away = (CargoStationBlockEntity) other.getBlockEntity(PERSIST_AIR_A);
        checks.check("s7.rift.single_delivery_and_return", sawRiftLanding
                && home.getTargetDimension().equals(TreraNative.dimensionId(other))
                && home.getStoredFe() == 1000 && away.getStoredFe() == 1000
                && home.countReadyDrones() == 1 && away.countReadyDrones() == 0
                && QaChecks.countStorageItems(away).getOrDefault("minecraft:amethyst_shard", 0) == 17);
        var boatDelivered = QaChecks.countStorageItems(portB);
        var droneDelivered = QaChecks.countStorageItems(airB);
        checks.check("s7.addon.cold_identity_and_components", ItemStack.isSameItemSameComponents(
                addonDrone(), airB.getItem(CargoStationBlockEntity.DRONE_BAY_START)));
        var portAStorage = QaChecks.countStorageItems(portA);

        checks.check("s7.cold.restarted_boat_delivered_all_20_diamonds_to_storage",
                boatDelivered.getOrDefault("minecraft:diamond_block", 0) == 20
                        && QaChecks.countOutboundItems(portB).isEmpty()
                        && portAStorage.getOrDefault("minecraft:netherite_block", 0) == 3
                        && portB != null && portB.findDockedBoat(level).isPresent(),
                "deliveredStorage=" + boatDelivered + ", originStoragePreserved=" + portAStorage);
        checks.check("s7.cold.restarted_drone_delivered_all_28_emeralds_to_storage",
                droneDelivered.getOrDefault("minecraft:emerald_block", 0) == 28
                        && QaChecks.countOutboundItems(airB).isEmpty()
                        && airB != null && airB.countReadyDrones() == 1,
                "deliveredStorage=" + droneDelivered);

        CommBaseStationBlockEntity reloadedComm =
                (CommBaseStationBlockEntity) level.getBlockEntity(PERSIST_COMM_STATION);
        checks.check("s7.cold.restarted_comm_base_station_ticks_standby_drain",
                reloadedComm != null
                        && reloadedComm.getStoredFe() < EXPECTED_COMM_FE
                        && reloadedComm.getStoredFe() > 8000L
                        && reloadedComm.isOnline()
                        && level.getBlockState(PERSIST_COMM_STATION).getValue(CommBaseStationBlock.ACTIVE),
                "postTickCommEu=" + (reloadedComm != null ? reloadedComm.getStoredFe() : -1));

        EnergyStationChecks.read(level, checks);
        readDone = true;
        return true;
    }
}
