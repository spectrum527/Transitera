package com.transitera.trera.forge.block;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.network.TransitStatusView;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import com.transitera.trera.core.WaterPathResult;
import com.transitera.trera.core.WaterPathfinder;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.forge.entity.ElectricCargoBoatEntity;
import com.transitera.trera.forge.gui.SmartPortMenu;
import com.transitera.trera.forge.network.S2CStationSyncPacket;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.forge.world.LevelWaterGrid;
import com.transitera.trera.forge.world.LogisticsLevelManager;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Block entity for {@link SmartPortBlock} ({@code trera:smart_port}).
 * <p>
 * 2-Zone slot layout matching {@code docs/GUI_LAYOUT.md}:
 * <ul>
 *   <li>{@code 0..26}: 27-slot Outbound Area (pending shipment)</li>
 *   <li>{@code 27..53}: 27-slot Storage Area (received cargo)</li>
 *   <li>{@code 54}: dedicated {@code mhera:single_use_battery} slot</li>
 *   <li>{@code 55..58}: 4 machine upgrade slots</li>
 * </ul>
 */
public class SmartPortBlockEntity extends AbstractLogisticsStationBlockEntity {

    public static final int SLOT_OUTBOUND_START = LogisticsConstants.STATION_OUTBOUND_START; // 0
    public static final int SLOT_OUTBOUND_COUNT = LogisticsConstants.STATION_OUTBOUND_SLOTS; // 27
    public static final int SLOT_STORAGE_START = LogisticsConstants.STATION_STORAGE_START; // 27
    public static final int SLOT_STORAGE_COUNT = LogisticsConstants.STATION_STORAGE_SLOTS; // 27
    public static final int SLOT_CARGO_START = 0;
    public static final int SLOT_CARGO_COUNT = LogisticsConstants.STATION_TOTAL_CARGO_SLOTS; // 54
    public static final int SLOT_BATTERY = 54;
    public static final int SLOT_UPGRADE_START = 55;
    public static final int TOTAL_SLOTS = LogisticsConstants.SMART_PORT_MACHINE_SLOTS; // 59

    private static final int LEGACY_TOTAL_SLOTS = 32;
    private static final int LEGACY_CARGO_COUNT = 27;
    private static final int LEGACY_SLOT_BATTERY = 27;
    private static final int LEGACY_SLOT_UPGRADE_START = 28;

    private static final double BOAT_DOCK_RADIUS = 3.5;
    private static final int GUI_POSITIVE_REVALIDATE_TICKS = 40;
    private static final int GUI_NEGATIVE_PROBE_COOLDOWN_TICKS = 100;
    private static final int REQUEST_SYNC_RECHECK_TICKS = 40;
    private static final int GUI_LOADED_PROBE_MAX_NODES = 4_096;

    @Nullable
    private BlockPos3i waterBerthPos = null;
    @Nullable
    private BlockPos3i lastCheckedOriginBerth = null;
    @Nullable
    private BlockPos3i lastCheckedTargetBerth = null;
    private boolean lastWaterConnected = false;
    private long lastWaterCheckTick = Long.MIN_VALUE;
    private boolean forceNextWaterProbe = true;
    private boolean hadDockedBoat = false;

    public SmartPortBlockEntity(BlockPos pos, BlockState state) {
        super(TreraRegistries.SMART_PORT_BE.get(), pos, state, TOTAL_SLOTS);
    }

    @Override
    public StationType stationType() {
        return StationType.SMART_PORT;
    }

    @Override
    public int cargoSlotCount() {
        return SLOT_CARGO_COUNT;
    }

    @Override
    protected int legacyTotalSlots() {
        return LEGACY_TOTAL_SLOTS;
    }

    @Override
    protected int remapLegacySlot(int legacySlot) {
        if (legacySlot >= 0 && legacySlot < LEGACY_CARGO_COUNT) {
            return SLOT_OUTBOUND_START + legacySlot;
        }
        if (legacySlot == LEGACY_SLOT_BATTERY) {
            return SLOT_BATTERY;
        }
        if (legacySlot >= LEGACY_SLOT_UPGRADE_START
                && legacySlot < LEGACY_SLOT_UPGRADE_START + LogisticsConstants.MACHINE_UPGRADE_SLOTS) {
            return SLOT_UPGRADE_START + (legacySlot - LEGACY_SLOT_UPGRADE_START);
        }
        return -1;
    }

    @Override
    public int batterySlotIndex() {
        return SLOT_BATTERY;
    }

    @Override
    public int upgradeStartIndex() {
        return SLOT_UPGRADE_START;
    }

    @Override
    protected BooleanProperty activeProperty() {
        return SmartPortBlock.ACTIVE;
    }

    /** Returns the currently detected adjacent water berth block, or {@code null} if none. */
    @Nullable
    public BlockPos3i getWaterBerthPos() {
        return this.waterBerthPos;
    }

    /** Marks the next GUI sync packet to perform an immediate live waterway verification. */
    public void requestImmediateWaterCheck() {
        this.forceNextWaterProbe = true;
    }

    /**
     * Requests a fresh waterway verification on the next GUI sync unless one was already performed
     * within the last few ticks (avoids redundant double-probing when opening the screen).
     */
    public void requestWaterCheckIfStale(ServerLevel level) {
        long now = level.getGameTime();
        if (this.lastWaterCheckTick == Long.MIN_VALUE
                || Math.abs(now - this.lastWaterCheckTick) >= REQUEST_SYNC_RECHECK_TICKS) {
            this.forceNextWaterProbe = true;
        }
    }

    @Override
    protected void onTargetChanged() {
        this.lastWaterConnected = false;
        this.forceNextWaterProbe = true;
    }

    /**
     * Re-scans adjacent horizontal water blocks (front face first, then other horizontal sides,
     * checking Y and Y-1) via {@link WaterPathfinder#findWaterBerth}.
     */
    @Nullable
    public BlockPos3i refreshWaterBerth(ServerLevel level) {
        Direction facing = getBlockState().hasProperty(SmartPortBlock.FACING)
                ? getBlockState().getValue(SmartPortBlock.FACING)
                : Direction.NORTH;
        return refreshWaterBerth(level, facing);
    }

    /**
     * Re-scans adjacent horizontal water blocks prioritizing {@code preferredFacing}.
     */
    @Nullable
    public BlockPos3i refreshWaterBerth(ServerLevel level, @Nullable Direction preferredFacing) {
        Direction facing = preferredFacing != null ? preferredFacing : Direction.NORTH;
        LevelWaterGrid grid = new LevelWaterGrid(level, false, 0);
        Optional<BlockPos3i> detected = WaterPathfinder.findWaterBerth(
                grid,
                TreraCoords.toCore(this.worldPosition),
                facing.getStepX(),
                facing.getStepZ()
        );
        BlockPos3i next = detected.orElse(null);
        if ((this.waterBerthPos == null && next != null)
                || (this.waterBerthPos != null && !this.waterBerthPos.equals(next))) {
            if (this.waterBerthPos != null) {
                LogisticsLevelManager.data(level).invalidateWaterRoutesForBerth(this.waterBerthPos);
            }
            this.waterBerthPos = next;
            this.forceNextWaterProbe = true;
            LogisticsLevelManager.stations(level).register(
                    TreraCoords.toCore(this.worldPosition),
                    StationType.SMART_PORT,
                    this.stationName,
                    this.waterBerthPos
            );
            LogisticsLevelManager.data(level).setDirty();
            setChanged();
        }
        return this.waterBerthPos;
    }

    /**
     * Spawns and docks an {@link ElectricCargoBoatEntity} directly at this Smart Port's water berth
     * when a player right-clicks the Smart Port holding {@code trera:electric_cargo_boat}.
     */
    public boolean spawnAndDockBoat(ServerLevel level, Player player, ItemStack boatStack) {
        BlockPos3i berth = refreshWaterBerth(level);
        syncRegistry(level);
        if (berth == null) {
            player.displayClientMessage(
                    Component.translatable(DispatchFailure.NO_WATER_BERTH.translationKey()),
                    true
            );
            setStatusKey(DispatchFailure.NO_WATER_BERTH.translationKey());
            return false;
        }
        if (findDockedBoat(level) != null) {
            player.displayClientMessage(Component.translatable("status.trera.boat_docked"), true);
            return false;
        }

        Vec3d surface = berth.waterSurfaceCenter();
        Direction facing = getBlockState().hasProperty(SmartPortBlock.FACING)
                ? getBlockState().getValue(SmartPortBlock.FACING)
                : Direction.NORTH;

        ElectricCargoBoatEntity boat = new ElectricCargoBoatEntity(
                TreraRegistries.ELECTRIC_CARGO_BOAT_ENTITY.get(),
                level
        );
        boat.setPos(surface.x(), surface.y(), surface.z());
        float yaw = facing.toYRot();
        boat.setYRot(yaw);
        boat.yRotO = yaw;

        if (!level.addFreshEntity(boat)) {
            return false;
        }
        if (!player.getAbilities().instabuild) {
            boatStack.shrink(1);
        }
        player.displayClientMessage(Component.translatable("status.trera.boat_docked"), true);
        setStatusKey("status.trera.boat_docked");
        this.dispatchCooldown = 0;
        return true;
    }

    /**
     * Finds the closest idle {@link ElectricCargoBoatEntity} docked within 3.5 blocks of this
     * Smart Port's water berth.
     */
    @Nullable
    public ElectricCargoBoatEntity findDockedBoat(ServerLevel level) {
        BlockPos3i berth = this.waterBerthPos != null ? this.waterBerthPos : refreshWaterBerth(level);
        if (berth == null) {
            return null;
        }
        Vec3 berthCenter = TreraCoords.toMc(berth.waterSurfaceCenter());
        AABB search = AABB.ofSize(berthCenter, BOAT_DOCK_RADIUS * 2.0, 3.0, BOAT_DOCK_RADIUS * 2.0);
        List<ElectricCargoBoatEntity> candidates = level.getEntitiesOfClass(
                ElectricCargoBoatEntity.class,
                search,
                boat -> !boat.isRemoved()
                        && !boat.isAutonomousTransit()
                        && boat.getTransitId() == null
                        && boat.position().distanceToSqr(berthCenter) <= BOAT_DOCK_RADIUS * BOAT_DOCK_RADIUS + 1.0
        );
        if (candidates.isEmpty()) {
            return null;
        }
        candidates.sort(Comparator
                .<ElectricCargoBoatEntity>comparingInt(b -> b.getPassengers().isEmpty() ? 1 : 0)
                .thenComparingDouble(b -> b.position().distanceToSqr(berthCenter)));
        return candidates.get(0);
    }

    /** Called by {@link LogisticsLevelManager} when a boat finishes docking at this Smart Port. */
    public void onBoatDocked() {
        this.hadDockedBoat = true;
        this.dispatchCooldown = 25;
        setStatusKey("status.trera.docked");
    }

    @Override
    public void syncRegistry(ServerLevel level) {
        if (this.waterBerthPos == null && level.hasChunkAt(this.worldPosition)) {
            refreshWaterBerth(level);
        }
        LogisticsLevelManager.stations(level).register(
                TreraCoords.toCore(this.worldPosition),
                StationType.SMART_PORT,
                this.stationName,
                this.waterBerthPos
        );
        LogisticsLevelManager.data(level).setDirty();
    }

    @Override
    protected void tickStation(ServerLevel level, long gameTime, boolean redstoneTriggered) {
        if (gameTime % 20 == 0) {
            BlockPos3i prev = this.waterBerthPos;
            BlockPos3i next = refreshWaterBerth(level);
            if ((prev == null) != (next == null) || (prev != null && !prev.equals(next))) {
                syncRegistry(level);
            }
        }

        boolean hasDockedBoatNow = findDockedBoat(level) != null;
        if (!this.hadDockedBoat && hasDockedBoatNow) {
            this.dispatchCooldown = 0;
        }
        this.hadDockedBoat = hasDockedBoatNow;

        boolean active = isChunkLoaderActive() || hasActiveTransitFromOrTo(level);
        setActiveBlockState(level, active);

        if (redstoneTriggered && this.dispatchCooldown <= 0) {
            if (!tryDispatch(level, false)) {
                this.dispatchCooldown = 20;
            } else {
                this.hadDockedBoat = findDockedBoat(level) != null;
            }
        }
    }

    @Override
    public boolean tryDispatch(ServerLevel level, boolean manualTrigger, boolean remoteTriggered) {
        return dispatchBoatInternal(level, manualTrigger, remoteTriggered, this.targetPos, this.autoReturn).success();
    }

    @Override
    public NetworkDispatchOutcome dispatchForNetwork(ServerLevel level, NetworkDispatchRequest request) {
        BlockPos resolvedTarget = request.targetPos() != null
                ? TreraCoords.toMc(request.targetPos())
                : this.targetPos;
        boolean resolvedAutoReturn = request.autoReturn() != null
                ? request.autoReturn()
                : this.autoReturn;
        return dispatchBoatInternal(
                level,
                request.ignoreRedstone(),
                request.remoteTriggered(),
                resolvedTarget,
                resolvedAutoReturn
        );
    }

    private NetworkDispatchOutcome dispatchBoatInternal(
            ServerLevel level,
            boolean manualTrigger,
            boolean remoteTriggered,
            @Nullable BlockPos effectiveTargetPos,
            boolean effectiveAutoReturn
    ) {
        refreshUpgradesIfNeeded();
        BlockPos3i originBerth = refreshWaterBerth(level);
        syncRegistry(level);

        boolean triggered = manualTrigger
                || this.upgrades.isRedstoneTriggered(level.hasNeighborSignal(this.worldPosition));
        if (!triggered) {
            setStatusKey(DispatchFailure.REDSTONE_INACTIVE.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.REDSTONE_INACTIVE);
        }
        if (effectiveTargetPos == null) {
            setStatusKey(DispatchFailure.NO_TARGET.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.NO_TARGET);
        }
        BlockPos3i originCore = TreraCoords.toCore(this.worldPosition);
        BlockPos3i targetCore = TreraCoords.toCore(effectiveTargetPos);
        if (originCore.equals(targetCore)) {
            setStatusKey(DispatchFailure.SAME_STATION.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.SAME_STATION);
        }

        Optional<StationEntry> targetEntryOpt = LogisticsLevelManager.stations(level).get(targetCore);
        if (targetEntryOpt.isEmpty() || targetEntryOpt.get().type() != StationType.SMART_PORT) {
            setStatusKey(DispatchFailure.TARGET_NOT_FOUND.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.TARGET_NOT_FOUND);
        }

        ElectricCargoBoatEntity boat = findDockedBoat(level);
        if (boat == null) {
            setStatusKey(DispatchFailure.NO_VEHICLE.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.NO_VEHICLE);
        }

        BlockPos3i targetBerth = resolveTargetBerth(level, effectiveTargetPos, targetEntryOpt.get());
        if (originBerth == null || targetBerth == null) {
            recordWaterCheckResult(originBerth, targetBerth, false, level.getGameTime());
            setStatusKey(DispatchFailure.NO_WATER_BERTH.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.NO_WATER_BERTH);
        }

        WaterPathResult route = LogisticsLevelManager.resolveWaterRoute(level, originBerth, targetBerth);
        recordWaterCheckResult(originBerth, targetBerth, route.connected(), level.getGameTime());
        if (!route.connected()) {
            DispatchFailure fail = route.failure() != null ? route.failure() : DispatchFailure.WATER_DISCONNECTED;
            setStatusKey(fail.translationKey());
            return NetworkDispatchOutcome.fail(fail);
        }

        boolean hasPrelaunchRider = !boat.getPassengers().isEmpty();
        VirtualTransitEngine.BoatDispatchRequest request = new VirtualTransitEngine.BoatDispatchRequest(
                null,
                originCore,
                targetCore,
                effectiveAutoReturn,
                true,
                true,
                hasPrelaunchRider,
                this.upgrades,
                this.storedFe,
                getBatteryCount(),
                this.energyPriority,
                null,
                route.waypoints()
        );

        VirtualTransitEngine engine = LogisticsLevelManager.engine(level);
        VirtualTransitEngine.DispatchResult result = engine.dispatchBoat(request, remoteTriggered);
        if (!result.isSuccess()) {
            String failureKey = result.failure().translationKey();
            if (result.failure() == DispatchFailure.EVENT_CANCELLED && !engine.lastCancellationReason().isBlank()) {
                failureKey = engine.lastCancellationReason();
            }
            setStatusKey(failureKey);
            return NetworkDispatchOutcome.fail(result.failure(), failureKey, engine.lastCancellationReason());
        }

        // Debit energy, load outgoing cargo into the boat's hold, snapshot into SavedData,
        // and clear the physical entity container while in autonomous transit to prevent chunk-reload dupes
        debitPayment(result.payment());
        int boatSlots = Math.min(
                boat.getCargoContainer().getContainerSize(),
                TransiteraApi.vehicles().fromVehicleKind(VehicleKind.ELECTRIC_CARGO_BOAT).cargoSlots()
        );
        loadOutgoingCargoInto(level, boat.getCargoContainer(), boatSlots);
        List<ItemStack> loadedCargo = boat.snapshotCargoList();
        boat.loadCargoList(List.of());
        LogisticsLevelManager.bindDispatchedBoat(level, result.transit(), boat, loadedCargo);

        this.dispatchCooldown = 20;
        setStatusKey("status.trera.dispatched");
        setActiveBlockState(level, true);
        setChanged();
        String dimId = level.dimension().location().toString();
        return NetworkDispatchOutcome.ok(
                TransitStatusView.fromTransitRecord(dimId, result.transit()),
                result.payment()
        );
    }

    private boolean hasActiveTransitFromOrTo(ServerLevel level) {
        BlockPos3i core = TreraCoords.toCore(this.worldPosition);
        for (TransitRecord rec : LogisticsLevelManager.activeTransits(level)) {
            if (rec.vehicleKind().isBoat()
                    && (rec.originPos().equals(core) || rec.targetPos().equals(core))) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static BlockPos3i resolveTargetBerth(
            ServerLevel level,
            @Nullable BlockPos targetBlockPos,
            StationEntry entry
    ) {
        if (targetBlockPos != null
                && level.isLoaded(targetBlockPos)
                && level.getBlockEntity(targetBlockPos) instanceof SmartPortBlockEntity targetPort) {
            return targetPort.refreshWaterBerth(level);
        }
        return entry.waterBerthPos();
    }

    private boolean verifyWaterConnectivityForGui(
            ServerLevel level,
            @Nullable BlockPos3i originBerth,
            @Nullable BlockPos3i targetBerth
    ) {
        long now = level.getGameTime();
        if (originBerth == null || targetBerth == null) {
            recordWaterCheckResult(originBerth, targetBerth, false, now);
            return false;
        }

        boolean pairChanged = !originBerth.equals(this.lastCheckedOriginBerth)
                || !targetBerth.equals(this.lastCheckedTargetBerth);
        boolean force = this.forceNextWaterProbe || pairChanged;
        long elapsed = this.lastWaterCheckTick == Long.MIN_VALUE
                ? Long.MAX_VALUE
                : Math.max(0L, now - this.lastWaterCheckTick);

        List<Vec3d> cached = LogisticsLevelManager.data(level).getCachedWaterRoute(originBerth, targetBerth);
        if (cached != null && !cached.isEmpty()) {
            boolean shouldRevalidate = force || !this.lastWaterConnected || elapsed >= GUI_POSITIVE_REVALIDATE_TICKS;
            if (!shouldRevalidate
                    || LogisticsLevelManager.isCachedRouteStillClearInLoadedChunks(level, originBerth, targetBerth, cached)) {
                recordWaterCheckResult(originBerth, targetBerth, true, now);
                clearStaleWaterFailureStatus();
                return true;
            }
            LogisticsLevelManager.data(level).invalidateWaterRoute(originBerth, targetBerth);
        }

        if (!force && !this.lastWaterConnected && elapsed < GUI_NEGATIVE_PROBE_COOLDOWN_TICKS) {
            return false;
        }

        // GUI status checks must never force unloaded chunks to load synchronously
        int probeLimit = Math.min(GUI_LOADED_PROBE_MAX_NODES, TransiteraApi.config().waterPathfindMaxNodes());
        WaterPathResult route = WaterPathfinder.findPath(
                new LevelWaterGrid(level, false, 0),
                originBerth,
                targetBerth,
                probeLimit
        );
        boolean connected = route.connected();
        if (connected) {
            LogisticsLevelManager.data(level).cacheWaterRoute(originBerth, targetBerth, route.waypoints());
        }
        recordWaterCheckResult(originBerth, targetBerth, connected, now);
        if (connected) {
            clearStaleWaterFailureStatus();
        }
        return connected;
    }

    private void recordWaterCheckResult(
            @Nullable BlockPos3i originBerth,
            @Nullable BlockPos3i targetBerth,
            boolean connected,
            long gameTime
    ) {
        this.lastCheckedOriginBerth = originBerth;
        this.lastCheckedTargetBerth = targetBerth;
        this.lastWaterConnected = connected;
        this.lastWaterCheckTick = gameTime;
        this.forceNextWaterProbe = false;
    }

    private void clearStaleWaterFailureStatus() {
        if (DispatchFailure.WATER_DISCONNECTED.translationKey().equals(this.statusKey)
                || DispatchFailure.NO_WATER_BERTH.translationKey().equals(this.statusKey)) {
            setStatusKey("status.trera.ready");
        }
    }

    @Override
    public S2CStationSyncPacket buildSyncPacket(ServerLevel level) {
        refreshUpgradesIfNeeded();
        BlockPos3i berth = refreshWaterBerth(level);
        boolean boatReady = findDockedBoat(level) != null;

        boolean waterConnected = false;
        if (berth != null && this.targetPos != null) {
            Optional<StationEntry> target = LogisticsLevelManager.stations(level).get(TreraCoords.toCore(this.targetPos));
            if (target.isPresent() && target.get().type() == StationType.SMART_PORT) {
                BlockPos3i targetBerth = resolveTargetBerth(level, this.targetPos, target.get());
                waterConnected = verifyWaterConnectivityForGui(level, berth, targetBerth);
            } else {
                recordWaterCheckResult(berth, null, false, level.getGameTime());
            }
        } else {
            recordWaterCheckResult(berth, null, false, level.getGameTime());
        }

        return new S2CStationSyncPacket(
                this.worldPosition,
                this.stationName,
                this.targetPos != null,
                this.targetPos == null ? BlockPos.ZERO : this.targetPos,
                this.autoReturn,
                this.energyPriority,
                this.storedFe,
                maxCapacityFe(),
                this.evaluatedUpgrades.ioUpgrades(),
                this.evaluatedUpgrades.inputFePerTick(),
                isChunkLoaderActive(),
                boatReady,
                berth != null,
                waterConnected,
                0,
                0,
                "",
                this.statusKey,
                buildTargetSummaries(level)
        );
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (this.waterBerthPos != null) {
            tag.putBoolean("HasBerth", true);
            tag.putInt("BerthX", this.waterBerthPos.x());
            tag.putInt("BerthY", this.waterBerthPos.y());
            tag.putInt("BerthZ", this.waterBerthPos.z());
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.getBoolean("HasBerth")) {
            this.waterBerthPos = new BlockPos3i(
                    tag.getInt("BerthX"),
                    tag.getInt("BerthY"),
                    tag.getInt("BerthZ")
            );
        } else {
            this.waterBerthPos = null;
        }
    }

    @Override
    public Component getDisplayName() {
        return this.stationName.isBlank()
                ? Component.translatable("container.trera.smart_port")
                : Component.literal(this.stationName);
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new SmartPortMenu(containerId, playerInventory, this);
    }
}
