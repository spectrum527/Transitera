package com.transitera.trera.forge.block;

import com.machinera.mhera.access.MachineAccess;
import com.machinera.mhera.power.FeItems;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.remote.RemoteStationAction;
import com.transitera.trera.api.remote.RemoteStationActionResult;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.api.remote.RemoteStationTarget;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.DroneStationLayout;
import com.transitera.trera.core.EnergyPriority;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.FeInput;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.PaymentPlan;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.forge.data.TreraDataLoader;
import com.transitera.trera.forge.network.S2CStationSyncPacket;
import com.transitera.trera.forge.network.TreraNetwork;
import com.transitera.trera.forge.util.ContainerIoHelper;
import com.transitera.trera.forge.util.LogisticsChunkTickets;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.forge.world.LogisticsLevelManager;
import com.transitera.trera.world.BatteryBays;
import com.transitera.trera.world.DroneLinks;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

/**
 * Shared base {@link BlockEntity} for {@link SmartPortBlockEntity} and {@link CargoStationBlockEntity}.
 * Integrates native FE, supported Machinera/Transitera machine
 * upgrades, 3x3 chunk-loading tickets (2 FE/t), strict 2-zone Outbound ({@code 0..26}) / Storage
 * ({@code 27..53}) cargo separation with atomic swap and legacy NBT migration, non-hybrid FE/battery
 * payment, station naming/targeting, and GUI sync packet construction.
 */
public abstract class AbstractLogisticsStationBlockEntity extends BlockEntity
        implements MenuProvider, WorldlyContainer, RemoteStationTarget {

    public static final int OUTBOUND_START = LogisticsConstants.STATION_OUTBOUND_START; // 0
    public static final int OUTBOUND_COUNT = LogisticsConstants.STATION_OUTBOUND_SLOTS; // 27
    public static final int OUTBOUND_END = OUTBOUND_START + OUTBOUND_COUNT; // 27
    public static final int STORAGE_START = LogisticsConstants.STATION_STORAGE_START; // 27
    public static final int STORAGE_COUNT = LogisticsConstants.STATION_STORAGE_SLOTS; // 27
    public static final int STORAGE_END = STORAGE_START + STORAGE_COUNT; // 54
    public static final int TOTAL_CARGO_SLOTS = LogisticsConstants.STATION_TOTAL_CARGO_SLOTS; // 54

    /** Current inventory NBT layout version (v2 = 2-zone 27 Outbound + 27 Storage). */
    public static final int LAYOUT_VERSION = 2;


    protected final NonNullList<ItemStack> items;
    private final int[] automatedSlots;

    protected long storedFe;
    private final FeInput input = new FeInput(() -> storedFe, amount -> storedFe = amount,
            () -> maxCapacityFe(), () -> this.evaluatedUpgrades.inputFePerTick());
    private LazyOptional<IEnergyStorage> energyCap = LazyOptional.of(this::createEnergyStorage);
    protected String stationName = "";
    @Nullable
    protected BlockPos targetPos = null;
    protected String targetDimension = "";
    protected boolean autoReturn = false;
    protected EnergyPriority energyPriority = EnergyPriority.FE_FIRST;
    protected String statusKey = "status.trera.ready";

    protected UpgradeSummary upgrades = UpgradeSummary.EMPTY;
    protected UpgradeSummary.EvaluatedUpgrades evaluatedUpgrades = UpgradeSummary.evaluate(Map.of());
    private boolean upgradesDirty = true;
    private long evaluatedCatalogGeneration = -1L;

    private boolean chunkTicketsHeld = false;
    private int heldChunkRadius = 0;
    protected boolean wasRedstoneTriggered = false;
    protected int dispatchCooldown = 0;

    private LazyOptional<? extends IItemHandler>[] sidedHandlers;

    protected AbstractLogisticsStationBlockEntity(
            BlockEntityType<?> type,
            BlockPos pos,
            BlockState state,
            int totalSlots
    ) {
        super(type, pos, state);
        this.items = NonNullList.withSize(totalSlots, ItemStack.EMPTY);
        int cargoCount = cargoSlotCount();
        this.automatedSlots = new int[cargoCount + 1];
        for (int i = 0; i < cargoCount; i++) {
            this.automatedSlots[i] = i;
        }
        this.automatedSlots[cargoCount] = batterySlotIndex();
        this.sidedHandlers = createSidedHandlers();
    }

    private LazyOptional<? extends IItemHandler>[] createSidedHandlers() {
        LazyOptional<? extends IItemHandler>[] handlers = SidedInvWrapper.create(this, Direction.values());
        if (stationType() == StationType.ENERGY_STATION) {
            for (Direction face : Direction.values()) {
                handlers[face.ordinal()] = LazyOptional.of(() -> new SidedInvWrapper(this, face) {
                    @Override
                    public int getSlotLimit(int slot) {
                        return slot < cargoSlotCount() ? 1 : super.getSlotLimit(slot);
                    }

                    @Override
                    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                        if (slot >= cargoSlotCount()) return super.insertItem(slot, stack, simulate);
                        return BatteryBays.insertOne(stack, one -> super.insertItem(slot, one, simulate));
                    }
                });
            }
        }
        return handlers;
    }

    /** Returns {@code true} if {@code slot} belongs to the Outbound zone ({@code 0..26}). */
    public static boolean isOutboundSlot(int slot) {
        return slot >= OUTBOUND_START && slot < OUTBOUND_END;
    }

    /** Returns {@code true} if {@code slot} belongs to the Storage zone ({@code 27..53}). */
    public static boolean isStorageSlot(int slot) {
        return slot >= STORAGE_START && slot < STORAGE_END;
    }

    /** Station category used for compatible route selection. */
    public abstract StationType stationType();

    /** Shared offset of the incoming bank, also the number of slots in either bank. */
    protected final int zoneSize() {
        return stationType() == StationType.ENERGY_STATION ? DroneStationLayout.ENERGY.zoneSize : OUTBOUND_COUNT;
    }

    /** Runs once per tick, independently of immediate neighbor redstone callbacks. */
    protected void tickPower(ServerLevel level, boolean triggered) {
    }

    /** Total internal 2-zone cargo slots starting at index 0 ({@code 54} = 27 Outbound + 27 Storage). */
    public int cargoSlotCount() {
        return TOTAL_CARGO_SLOTS;
    }

    /** Legacy v1 total inventory slot count used for NBT migration when {@code LayoutVersion < 2}. */
    protected abstract int legacyTotalSlots();

    /** Maps a legacy v1 slot index to its v2 slot index, or {@code -1} if invalid. */
    protected abstract int remapLegacySlot(int legacySlot);

    /** Slot index of the dedicated {@code mhera:single_use_battery} slot. */
    public abstract int batterySlotIndex();

    /** First slot index of the 4 machine upgrade slots ({@code [first, first + 4)}). */
    public abstract int upgradeStartIndex();

    /** {@link BooleanProperty} for the block's active state indicator. */
    protected abstract BooleanProperty activeProperty();

    /** Station-specific per-tick logic invoked by {@link #serverTick(ServerLevel)}. */
    protected abstract void tickStation(ServerLevel level, long gameTime, boolean redstoneTriggered);

    /** Manually or automatically attempts to dispatch a vehicle from this station. */
    public boolean tryDispatch(ServerLevel level, boolean manualTrigger) {
        return tryDispatch(level, manualTrigger, false);
    }

    /** Manually or automatically attempts to dispatch a vehicle, flagging remote triggers for events. */
    public abstract boolean tryDispatch(ServerLevel level, boolean manualTrigger, boolean remoteTriggered);

    /** Executes a programmatic dispatch request from {@link com.transitera.trera.api.network.LogisticsNetworkApi}. */
    public abstract NetworkDispatchOutcome dispatchForNetwork(ServerLevel level, NetworkDispatchRequest request);

    /** Registers or updates this station in the dimension's {@link com.transitera.trera.core.StationRegistry}. */
    public abstract void syncRegistry(ServerLevel level);

    /** Builds the S2C sync packet for GUI clients. */
    public abstract S2CStationSyncPacket buildSyncPacket(ServerLevel level);

    // --- Lifecycle & Server Tick ---

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level instanceof ServerLevel serverLevel) {
            refreshUpgradesIfNeeded();
            syncRegistry(serverLevel);
        }
    }

    @Override
    public void setRemoved() {
        unlinkResources();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        unlinkResources();
        super.onChunkUnloaded();
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        energyCap.invalidate();
        for (LazyOptional<? extends IItemHandler> handler : sidedHandlers) {
            handler.invalidate();
        }
    }

    @Override
    public void reviveCaps() {
        super.reviveCaps();
        energyCap = LazyOptional.of(this::createEnergyStorage);
        this.sidedHandlers = createSidedHandlers();
    }

    private void unlinkResources() {
        if (this.level instanceof ServerLevel serverLevel) {
            releaseChunkTickets(serverLevel);
        }
    }

    /**
     * Authoritative per-tick server update for both Smart Ports and Cargo Stations.
     */
    public final void serverTick(ServerLevel level) {
        long gameTime = level.getGameTime();


        refreshUpgradesIfNeeded();

        if (this.evaluatedUpgrades.shouldChunkLoad(this.storedFe)) {
            this.storedFe = Math.max(0L, this.storedFe - EnergyUnits.wholeFe(this.evaluatedUpgrades.chunkLoaderStandbyDrainFePerTick()));
            int desiredRadius = Math.max(1, this.evaluatedUpgrades.chunkLoaderRadius());
            if (!this.chunkTicketsHeld || this.heldChunkRadius != desiredRadius) {
                if (this.chunkTicketsHeld) {
                    LogisticsChunkTickets.releaseArea(level, this.worldPosition, this.heldChunkRadius);
                }
                LogisticsChunkTickets.holdArea(level, this.worldPosition, desiredRadius);
                this.chunkTicketsHeld = true;
                this.heldChunkRadius = desiredRadius;
                LogisticsLevelManager.markChunkLoaderTakenOver(level, this.worldPosition);
            }
            LogisticsLevelManager.data(level).setChunkLoaderStation(TreraCoords.toCore(this.worldPosition), true);
            setChanged();
        } else {
            releaseChunkTickets(level);
            LogisticsLevelManager.data(level).setChunkLoaderStation(TreraCoords.toCore(this.worldPosition), false);
        }

        // Periodic strict 2-zone upgrade automation:
        // ejector_upgrade -> pushes strictly from Storage (27..53)
        // pulling_upgrade -> pulls strictly into Outbound (0..26)
        int ioPeriod = this.upgrades.overclockerCount() > 0 ? 2 : 5;
        if (gameTime % ioPeriod == 0) {
            if (this.upgrades.hasEjector()) {
                ejectStorageArea(level);
            }
            if (this.upgrades.hasPulling()) {
                pullIntoOutboundArea(level);
            }
        }

        if (this.dispatchCooldown > 0) {
            this.dispatchCooldown--;
        }

        boolean rawRedstone = level.hasNeighborSignal(this.worldPosition);
        boolean triggered = this.upgrades.isRedstoneTriggered(rawRedstone);
        if (triggered && !this.wasRedstoneTriggered) {
            // Rising edge triggers dispatch immediately even for 1-tick pulses
            this.dispatchCooldown = 0;
        }
        this.wasRedstoneTriggered = triggered;

        tickPower(level, triggered);
        tickStation(level, gameTime, triggered);
    }

    /**
     * Handles immediate block neighbor updates so 1-tick redstone pulses trigger a rising-edge
     * dispatch without waiting for the next server tick.
     */
    public void onNeighborRedstoneChanged(ServerLevel level) {
        refreshUpgradesIfNeeded();
        boolean triggered = this.upgrades.isRedstoneTriggered(level.hasNeighborSignal(this.worldPosition));
        if (triggered && !this.wasRedstoneTriggered) {
            this.wasRedstoneTriggered = true;
            this.dispatchCooldown = 0;
            tryDispatch(level, false);
        } else if (!triggered) {
            this.wasRedstoneTriggered = false;
        }
    }

    private void releaseChunkTickets(ServerLevel level) {
        if (this.chunkTicketsHeld) {
            LogisticsChunkTickets.releaseArea(
                    level,
                    this.worldPosition,
                    this.heldChunkRadius > 0 ? this.heldChunkRadius : LogisticsConstants.CHUNK_LOADER_RADIUS
            );
            this.chunkTicketsHeld = false;
            this.heldChunkRadius = 0;
        }
    }

    /** Updates the blockstate {@code active} property only when it changes. */
    protected void setActiveBlockState(ServerLevel level, boolean active) {
        BlockState state = getBlockState();
        BooleanProperty prop = activeProperty();
        if (state.hasProperty(prop) && state.getValue(prop) != active) {
            level.setBlock(this.worldPosition, state.setValue(prop, active), Block.UPDATE_CLIENTS);
        }
    }

    /** Real station balance in FE. */
    public long getStoredFe() { return storedFe; }

    /** The old balance remains usable after storage upgrades are removed. */
    public long maxCapacityFe() {
        refreshUpgradesIfNeeded();
        return Math.max(storedFe, EnergyUnits.wholeFe(evaluatedUpgrades.maxCapacityFe()));
    }

    public UpgradeSummary getUpgrades() {
        refreshUpgradesIfNeeded();
        return this.upgrades;
    }

    /** Returns the lossless evaluated upgrade summary incorporating custom addon upgrades. */
    public UpgradeSummary.EvaluatedUpgrades getEvaluatedUpgrades() {
        refreshUpgradesIfNeeded();
        return this.evaluatedUpgrades;
    }

    /** Returns {@code true} if the chunk-loading upgrade is actively holding forced chunk tickets. */
    public boolean isChunkLoaderActive() {
        return this.chunkTicketsHeld;
    }

    /** Returns the total battery fuel credits available in the battery slot. */
    public int getBatteryCount() {
        ItemStack stack = this.items.get(batterySlotIndex());
        int creditPerItem = TreraCoords.batteryFuelCredit(stack);
        if (stack.isEmpty() || creditPerItem <= 0) {
            return 0;
        }
        return Math.multiplyExact(stack.getCount(), creditPerItem);
    }

    /** Debits an approved non-hybrid {@link PaymentPlan} from FE or single-use battery fuel items. */
    public void debitPayment(PaymentPlan plan) {
        if (plan == null || !plan.isPayable()) {
            return;
        }
        if (plan.isFe()) {
            this.storedFe = Math.max(0L, this.storedFe - plan.feToSpend());
            setChanged();
        } else if (plan.isBattery()) {
            ItemStack stack = this.items.get(batterySlotIndex());
            int creditPerItem = Math.max(1, TreraCoords.batteryFuelCredit(stack));
            int itemsToConsume = (plan.batteriesToSpend() + creditPerItem - 1) / creditPerItem;
            removeItem(batterySlotIndex(), itemsToConsume);
            setChanged();
        }
    }

    /** Returns the 4 installed machine upgrade {@link ItemStack}s. */
    public List<ItemStack> getUpgradeStacks() {
        int start = upgradeStartIndex();
        List<ItemStack> list = new ArrayList<>(LogisticsConstants.MACHINE_UPGRADE_SLOTS);
        for (int i = 0; i < LogisticsConstants.MACHINE_UPGRADE_SLOTS; i++) {
            ItemStack stack = this.items.get(start + i);
            if (!stack.isEmpty()) {
                list.add(stack);
            }
        }
        return list;
    }

    /** Slot merges can change stack counts without calling the container's setItem method. */
    public void invalidateUpgrades() {
        upgradesDirty = true;
    }

    protected void refreshUpgradesIfNeeded() {
        long currentGen = TreraDataLoader.reloadGeneration();
        if (!this.upgradesDirty && this.evaluatedCatalogGeneration == currentGen) {
            return;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        int start = upgradeStartIndex();
        for (int i = 0; i < LogisticsConstants.MACHINE_UPGRADE_SLOTS; i++) {
            ItemStack stack = this.items.get(start + i);
            if (!stack.isEmpty()) {
                String id = TreraCoords.itemId(stack);
                if (!id.isEmpty()) {
                    counts.merge(id, stack.getCount(), Integer::sum);
                }
            }
        }
        this.evaluatedUpgrades = UpgradeSummary.evaluate(counts, stationType());
        this.upgrades = this.evaluatedUpgrades.summary();
        this.evaluatedCatalogGeneration = currentGen;
        this.upgradesDirty = false;
    }

    // --- Open RemoteStationTarget Implementation ---

    @Override
    public RemoteStationSnapshot snapshot() {
        refreshUpgradesIfNeeded();
        String dimId = this.level != null ? this.level.dimension().location().toString() : "minecraft:overworld";
        return new RemoteStationSnapshot(
                dimId,
                TreraCoords.toCore(this.worldPosition),
                stationType().blockId(),
                TreraCoords.blockId(getBlockState().getBlock()),
                this.stationName,
                !isRemoved(),
                this.statusKey,
                this.storedFe,
                maxCapacityFe(),
                Map.of()
        );
    }

    @Override
    public RemoteStationActionResult performAction(RemoteStationAction action) {
        if (action == null || !(this.level instanceof ServerLevel serverLevel)) {
            return RemoteStationActionResult.fail("status.trera.failure.target_not_found");
        }
        return switch (action.actionId()) {
            case RemoteStationAction.ACTION_DISPATCH -> {
                boolean ok = tryDispatch(serverLevel, true, true);
                yield ok
                        ? RemoteStationActionResult.ok("status.trera.dispatched", true)
                        : RemoteStationActionResult.fail(this.statusKey);
            }
            case RemoteStationAction.ACTION_TOGGLE_AUTO_RETURN -> {
                toggleAutoReturn();
                yield RemoteStationActionResult.ok("status.trera.target_updated", false);
            }
            case RemoteStationAction.ACTION_TOGGLE_PRIORITY -> {
                toggleEnergyPriority();
                yield RemoteStationActionResult.ok("status.trera.target_updated", false);
            }
            case RemoteStationAction.ACTION_SET_TARGET -> {
                try {
                    String clear = action.parameter("clear", "");
                    if ("true".equalsIgnoreCase(clear)) {
                        setTargetPos(null);
                    } else {
                        int x = Integer.parseInt(action.parameter("x", "0"));
                        int y = Integer.parseInt(action.parameter("y", "0"));
                        int z = Integer.parseInt(action.parameter("z", "0"));
                        setTargetPos(new BlockPos(x, y, z));
                    }
                    yield RemoteStationActionResult.ok("status.trera.target_updated", false);
                } catch (NumberFormatException ex) {
                    yield RemoteStationActionResult.fail("status.trera.failure.no_target", ex.getMessage());
                }
            }
            default -> RemoteStationActionResult.fail("status.trera.failure.target_not_found",
                    "Unsupported action: " + action.actionId());
        };
    }

    // --- Strict 2-Zone Cargo I/O (Outbound 0..26 / Storage 27..53) ---

    /**
     * Unloads arriving vehicle cargo into the Storage zone ({@code 27..53}). If an Machinera
     * {@code ejector_upgrade} / {@code advanced_ejector_upgrade} is installed, immediately ejects
     * from Storage / overflow through configured ejector faces so full 36-slot Heavy Drones and
     * 54-slot Boats unload smoothly. Any overflow that still cannot fit is returned to remain
     * safely inside the vehicle ({@code ARRIVED_UNLOADING}) for retry with zero item loss.
     *
     * @return any stacks that could not fit into Storage (or ejector targets when installed)
     */
    public List<ItemStack> unloadIncomingCargo(ServerLevel level, List<ItemStack> cargo) {
        if (cargo == null || cargo.isEmpty()) {
            return List.of();
        }
        refreshUpgradesIfNeeded();
        boolean hasEjector = this.upgrades.hasEjector();
        List<ItemStack> upgradeStacks = hasEjector ? getUpgradeStacks() : List.of();
        List<Direction> pushFaces = hasEjector
                ? ContainerIoHelper.resolvePushFaces(upgradeStacks)
                : List.of();
        boolean ejectorBlocked = pushFaces.isEmpty();
        List<ItemStack> remaining = new ArrayList<>();

        for (ItemStack raw : cargo) {
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            ItemStack leftover = ContainerIoHelper.insertIntoContainer(
                    this, zoneSize(), cargoSlotCount(), raw.copy()
            );
            if (!leftover.isEmpty() && hasEjector && !ejectorBlocked) {
                int freed = ejectStorageSlotsUnlimited(level, pushFaces, upgradeStacks);
                if (freed > 0) {
                    leftover = ContainerIoHelper.insertIntoContainer(
                            this, zoneSize(), cargoSlotCount(), leftover
                    );
                }
                if (!leftover.isEmpty()) {
                    int before = leftover.getCount();
                    leftover = ContainerIoHelper.pushToAdjacent(level, this.worldPosition, pushFaces, leftover, upgradeStacks);
                    if (freed == 0 && leftover.getCount() == before) {
                        ejectorBlocked = true;
                    }
                }
            }
            if (!leftover.isEmpty()) {
                remaining.add(leftover);
            }
        }
        if (hasEjector && !ejectorBlocked) {
            ejectStorageSlotsUnlimited(level, pushFaces, upgradeStacks);
        }
        setChanged();
        return remaining;
    }

    /**
     * Loads outgoing cargo for a departing vehicle into {@code destination} (up to {@code maxSlots}
     * slots): drains ONLY the Outbound zone ({@code 0..26}) — never touching Storage ({@code 27..53}).
     * If an Machinera {@code pulling_upgrade} / {@code advanced_pulling_upgrade} is installed AND the
     * vehicle still has free space after draining Outbound (e.g. 36-slot Heavy Drone or 54-slot Boat),
     * pulls remaining capacity strictly from configured pulling upgrade faces. When no pulling upgrade
     * is installed, adjacent chests are never touched during launch.
     */
    protected void loadOutgoingCargoInto(ServerLevel level, Container destination, int maxSlots) {
        refreshUpgradesIfNeeded();

        // 1. Drain ONLY Outbound slots (0..26) — NEVER touch Storage (27..53)
        for (int slot = OUTBOUND_START; slot < zoneSize(); slot++) {
            ItemStack stack = this.items.get(slot);
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack leftover = ContainerIoHelper.insertIntoContainer(destination, 0, maxSlots, stack);
            this.items.set(slot, leftover);
        }

        // 2. If pulling upgrade is installed AND vehicle still has free space, pull from configured faces
        if (this.upgrades.hasPulling() && hasFreeSpace(destination, maxSlots)) {
            List<ItemStack> upgradeStacks = getUpgradeStacks();
            List<Direction> pullFaces = ContainerIoHelper.resolvePullFaces(upgradeStacks);
            if (!pullFaces.isEmpty()) {
                Set<Direction> excluded = this.upgrades.hasEjector()
                        ? copyToDirectionSet(ContainerIoHelper.resolvePushFaces(upgradeStacks))
                        : Set.of();
                ContainerIoHelper.pullFromAdjacentInto(
                        level,
                        this.worldPosition,
                        pullFaces,
                        excluded,
                        destination,
                        0,
                        maxSlots,
                        maxSlots * 64,
                        upgradeStacks
                );
            }
        }
        setChanged();
    }

    private static boolean hasFreeSpace(Container destination, int maxSlots) {
        int limit = Math.min(maxSlots, destination.getContainerSize());
        for (int i = 0; i < limit; i++) {
            ItemStack stack = destination.getItem(i);
            if (stack.isEmpty()) {
                return true;
            }
            int slotLimit = Math.min(stack.getMaxStackSize(), destination.getMaxStackSize());
            if (stack.getCount() < slotLimit) {
                return true;
            }
        }
        return false;
    }

    private static Set<Direction> copyToDirectionSet(List<Direction> faces) {
        return faces.isEmpty() ? Set.of() : EnumSet.copyOf(faces);
    }

    private void ejectStorageArea(ServerLevel level) {
        List<ItemStack> upgradeStacks = getUpgradeStacks();
        List<Direction> pushFaces = ContainerIoHelper.resolvePushFaces(upgradeStacks);
        if (stationType() == StationType.ENERGY_STATION) {
            pushFaces = pushFaces.stream().filter(face -> MachineAccess.allowsUpgrade(this, face, true, false)).toList();
        }
        if (pushFaces.isEmpty()) {
            return;
        }
        int budget = this.evaluatedUpgrades.transferRatePerTick();
        boolean changed = false;

        for (int slot = zoneSize(); slot < cargoSlotCount() && budget > 0; slot++) {
            ItemStack stack = this.items.get(slot);
            if (stack.isEmpty() || (stationType() == StationType.ENERGY_STATION && FeItems.stored(stack) > 0)) {
                continue;
            }
            int moveCount = Math.min(budget, stack.getCount());
            ItemStack probe = stack.copy();
            probe.setCount(moveCount);
            ItemStack leftover = ContainerIoHelper.pushToAdjacent(level, this.worldPosition, pushFaces, probe, upgradeStacks);
            int pushed = moveCount - leftover.getCount();
            if (pushed > 0) {
                stack.shrink(pushed);
                budget -= pushed;
                if (stack.isEmpty()) {
                    this.items.set(slot, ItemStack.EMPTY);
                }
                changed = true;
            }
        }
        if (changed) {
            setChanged();
        }
    }

    private int ejectStorageSlotsUnlimited(ServerLevel level, List<Direction> pushFaces, List<ItemStack> upgradeStacks) {
        if (pushFaces.isEmpty()) {
            return 0;
        }
        int totalPushed = 0;
        for (int slot = zoneSize(); slot < cargoSlotCount(); slot++) {
            ItemStack stack = this.items.get(slot);
            if (stack.isEmpty()) {
                continue;
            }
            int before = stack.getCount();
            ItemStack leftover = ContainerIoHelper.pushToAdjacent(
                    level, this.worldPosition, pushFaces, stack.copy(), upgradeStacks
            );
            int pushed = before - leftover.getCount();
            if (pushed > 0) {
                this.items.set(slot, leftover);
                totalPushed += pushed;
            }
        }
        return totalPushed;
    }

    private void pullIntoOutboundArea(ServerLevel level) {
        List<ItemStack> upgradeStacks = getUpgradeStacks();
        List<Direction> pullFaces = ContainerIoHelper.resolvePullFaces(upgradeStacks);
        if (stationType() == StationType.ENERGY_STATION) {
            pullFaces = pullFaces.stream().filter(face -> MachineAccess.allowsUpgrade(this, face, false, false)).toList();
        }
        if (pullFaces.isEmpty()) {
            return;
        }
        Set<Direction> excluded = this.upgrades.hasEjector()
                ? copyToDirectionSet(ContainerIoHelper.resolvePushFaces(upgradeStacks))
                : Set.of();
        int budget = this.evaluatedUpgrades.transferRatePerTick();
        ContainerIoHelper.pullFromAdjacentInto(
                level,
                this.worldPosition,
                pullFaces,
                excluded,
                this,
                OUTBOUND_START,
                zoneSize(),
                budget,
                upgradeStacks
        );
    }

    /**
     * Swaps the two cargo banks without touching equipment or upgrades.
     */
    public void swapCargoZones() {
        for (int i = 0; i < zoneSize(); i++) {
            int outboundIdx = OUTBOUND_START + i;
            int storageIdx = zoneSize() + i;
            ItemStack outStack = this.items.get(outboundIdx);
            ItemStack storageStack = this.items.get(storageIdx);
            this.items.set(outboundIdx, storageStack);
            this.items.set(storageIdx, outStack);
        }
        this.statusKey = stationType() == StationType.ENERGY_STATION ? "status.trera.batteries_swapped" : "status.trera.swapped";
        setChanged();
    }

    // --- Station Configuration & GUI Actions ---

    public String getStationName() {
        return this.stationName;
    }

    public void setStationName(String name) {
        String cleaned = name == null ? "" : name.trim();
        if (cleaned.length() > 32) {
            cleaned = cleaned.substring(0, 32);
        }
        this.stationName = cleaned;
        this.statusKey = "status.trera.name_saved";
        setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            syncRegistry(serverLevel);
        }
    }

    @Nullable
    public BlockPos getTargetPos() {
        return this.targetPos;
    }

    public void setTargetPos(@Nullable BlockPos target) {
        setTargetAddress(target, "");
    }

    /** Empty for coordinate-only, same-world targets. */
    public String getTargetDimension() {
        return targetDimension;
    }

    /** Stores one complete address so equal XYZ values in different worlds remain distinct. */
    public void setTargetAddress(BlockPos pos, String dimension) {
        BlockPos next = pos == null ? null : pos.immutable();
        String nextDimension = next == null || dimension == null || !stationType().isDroneStation()
                ? "" : dimension;
        boolean changed = (this.targetPos == null) != (next == null)
                || (this.targetPos != null && !this.targetPos.equals(next));
        changed |= !targetDimension.equals(nextDimension);
        targetDimension = nextDimension;
        this.targetPos = next;
        if (changed) {
            onTargetChanged();
        }
        this.statusKey = this.targetPos == null
                ? DispatchFailure.NO_TARGET.translationKey()
                : "status.trera.target_updated";
        setChanged();
    }

    /** Subclass hook invoked whenever the configured target position changes. */
    protected void onTargetChanged() {
    }

    /** The GUI and target arrows share the same ordered address list. */
    protected List<DroneLinks.Target> compatibleTargets(ServerLevel level) {
        return DroneLinks.targets(level, TreraCoords.toCore(worldPosition), stationType(),
                getUpgrades().dimensionRiftCount() > 0, LogisticsLevelManager::stations);
    }

    /** Selects the previous or next compatible station. Typed coordinates always select a local target. */
    public void cycleTarget(ServerLevel level, int delta) {
        DroneLinks.Target next = DroneLinks.cycle(compatibleTargets(level), targetPos, targetDimension, delta);
        if (next == null) {
            setTargetPos(null);
            setStatusKey(DispatchFailure.TARGET_NOT_FOUND.translationKey());
            return;
        }
        setTargetAddress(next.pos(), next.dimension());
    }

    public boolean isAutoReturn() {
        return this.autoReturn;
    }

    public void setAutoReturn(boolean autoReturn) {
        this.autoReturn = autoReturn;
        setChanged();
    }

    public void toggleAutoReturn() {
        setAutoReturn(!this.autoReturn);
    }

    public EnergyPriority getEnergyPriority() {
        return this.energyPriority;
    }

    public void setEnergyPriority(EnergyPriority priority) {
        this.energyPriority = priority == null ? EnergyPriority.FE_FIRST : priority;
        setChanged();
    }

    public void toggleEnergyPriority() {
        setEnergyPriority(this.energyPriority.toggle());
    }

    public String getStatusKey() {
        return this.statusKey;
    }

    public void setStatusKey(String statusKey) {
        if (statusKey != null && !statusKey.equals(this.statusKey)) {
            this.statusKey = statusKey;
            setChanged();
        }
    }

    /** Sends an up-to-date {@link S2CStationSyncPacket} to {@code player}. */
    public void sendSyncTo(ServerPlayer player) {
        if (this.level instanceof ServerLevel serverLevel) {
            TreraNetwork.sendToPlayer(player, buildSyncPacket(serverLevel));
        }
    }

    protected List<S2CStationSyncPacket.TargetSummary> buildTargetSummaries(ServerLevel level) {
        BlockPos3i origin = TreraCoords.toCore(this.worldPosition);
        List<DroneLinks.Target> entries = DroneLinks.forSync(compatibleTargets(level), targetPos, targetDimension);
        List<S2CStationSyncPacket.TargetSummary> list = new ArrayList<>(entries.size());
        for (DroneLinks.Target target : entries) {
            StationEntry entry = target.entry();
            list.add(new S2CStationSyncPacket.TargetSummary(
                    TreraCoords.toMc(entry.pos()),
                    entry.displayName(),
                    target.dimension(),
                    target.distance(origin),
                    entry.freeBays(),
                    entry.maxDroneBays(),
                    entry.waterBerthPos() != null
            ));
        }
        return list;
    }

    // --- WorldlyContainer & Forge Capability ---

    @Override
    public int getContainerSize() {
        return this.items.size();
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack stack : this.items) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return this.items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack removed = ContainerHelper.removeItem(this.items, slot, amount);
        if (!removed.isEmpty()) {
            onSlotChanged(slot);
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack removed = ContainerHelper.takeItem(this.items, slot);
        if (!removed.isEmpty()) {
            onSlotChanged(slot);
        }
        return removed;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (stationType() == StationType.ENERGY_STATION && slot < cargoSlotCount()
                && !stack.isEmpty() && (!BatteryBays.accepts(stack) || stack.getCount() != 1)) return;
        this.items.set(slot, stack);
        int limit = getSlotMaxStackSize(slot, stack);
        if (!stack.isEmpty() && stack.getCount() > limit) {
            stack.setCount(limit);
        }
        onSlotChanged(slot);
        setChanged();
    }

    protected int getSlotMaxStackSize(int slot, ItemStack stack) {
        if (slot == batterySlotIndex()) {
            return LogisticsConstants.SINGLE_USE_BATTERY_STACK_LIMIT;
        }
        return Math.min(getMaxStackSize(), stack.isEmpty() ? getMaxStackSize() : stack.getMaxStackSize());
    }

    protected void onSlotChanged(int slot) {
        if (slot == batterySlotIndex() && !this.items.get(slot).isEmpty()) {
            this.dispatchCooldown = 0;
        }
        int upgStart = upgradeStartIndex();
        if (slot >= upgStart && slot < upgStart + LogisticsConstants.MACHINE_UPGRADE_SLOTS) {
            this.upgradesDirty = true;
        }
    }

    /**
     * Computes the vanilla 0..15 Redstone Comparator analog output signal strictly over the
     * Outbound cargo zone {@code [0, 27)}, excluding Storage ({@code 27..53}), batteries,
     * RF chips, docked drones, and machine upgrades.
     */
    public int getCargoComparatorSignal() {
        if (zoneSize() <= 0) {
            return 0;
        }
        int nonEmpty = 0;
        float fillFractionSum = 0.0F;
        for (int i = OUTBOUND_START; i < zoneSize(); i++) {
            ItemStack stack = this.items.get(i);
            if (!stack.isEmpty()) {
                int maxStack = getSlotMaxStackSize(i, stack);
                fillFractionSum += (float) stack.getCount() / (float) maxStack;
                nonEmpty++;
            }
        }
        fillFractionSum /= (float) zoneSize();
        return Mth.floor(fillFractionSum * 14.0F) + (nonEmpty > 0 ? 1 : 0);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot >= 0 && slot < cargoSlotCount()) {
            return stationType() != StationType.ENERGY_STATION || BatteryBays.accepts(stack);
        }
        if (slot == batterySlotIndex()) {
            return TreraCoords.isSingleUseBattery(stack);
        }
        int upgStart = upgradeStartIndex();
        if (slot >= upgStart && slot < upgStart + LogisticsConstants.MACHINE_UPGRADE_SLOTS) {
            String id = TreraCoords.itemId(stack);
            return UpgradeSummary.isSupportedUpgrade(id)
                    && DroneLinks.canInstall(this, upgStart, slot, stack, id, stationType().isDroneStation());
        }
        return false;
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return this.automatedSlots;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction direction) {
        if (stationType() == StationType.ENERGY_STATION) {
            if (!MachineAccess.allowsInput(this, direction)) return false;
            if (slot >= 0 && slot < zoneSize()) {
                return getItem(slot).isEmpty() && stack.getCount() == 1 && BatteryBays.accepts(stack);
            }
        } else if (isOutboundSlot(slot)) {
            return true;
        }
        if (slot == batterySlotIndex()) {
            return TreraCoords.isSingleUseBattery(stack);
        }
        return false;
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction direction) {
        if (stationType() == StationType.ENERGY_STATION) {
            return slot >= zoneSize() && slot < cargoSlotCount() && MachineAccess.allowsOutput(this, direction);
        }
        return isStorageSlot(slot);
    }

    @Override
    public boolean stillValid(Player player) {
        if (this.level == null || this.level.getBlockEntity(this.worldPosition) != this) {
            return false;
        }
        return player.distanceToSqr(
                this.worldPosition.getX() + 0.5,
                this.worldPosition.getY() + 0.5,
                this.worldPosition.getZ() + 0.5
        ) <= 64.0;
    }

    @Override
    public void clearContent() {
        this.items.clear();
        this.upgradesDirty = true;
    }

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
        if (!this.remove && side != null && cap == ForgeCapabilities.ENERGY) {
            return energyCap.cast();
        }
        if (!this.remove && cap == ForgeCapabilities.ITEM_HANDLER) {
            Direction resolved = side == null ? Direction.UP : side;
            return this.sidedHandlers[resolved.ordinal()].cast();
        }
        return super.getCapability(cap, side);
    }

    // --- NBT Persistence & Legacy Migration ---

    private IEnergyStorage createEnergyStorage() {
        return new IEnergyStorage() {
            @Override
            public int receiveEnergy(int offered, boolean simulate) {
                if (isRemoved() || !(level instanceof ServerLevel server)) {
                    return 0;
                }
                int accepted = input.receive(server.getGameTime(), offered, simulate);
                if (!simulate && accepted > 0) {
                    setChanged();
                }
                return accepted;
            }

            @Override public int extractEnergy(int amount, boolean simulate) { return 0; }
            @Override public int getEnergyStored() { return EnergyUnits.display(input.stored()); }
            @Override public int getMaxEnergyStored() { return EnergyUnits.display(input.capacity()); }
            @Override public boolean canExtract() { return false; }
            @Override public boolean canReceive() { return !isRemoved(); }
        };
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("LayoutVersion", LAYOUT_VERSION);
        ContainerHelper.saveAllItems(tag, this.items);
        tag.putLong("fe", storedFe);
        tag.putString("StationName", this.stationName);
        tag.putBoolean("AutoReturn", this.autoReturn);
        tag.putInt("EnergyPriority", this.energyPriority.ordinal());
        tag.putString("StatusKey", this.statusKey);
        if (this.targetPos != null) {
            tag.putBoolean("HasTarget", true);
            tag.putString("TargetDimension", targetDimension);
            tag.putInt("TargetX", this.targetPos.getX());
            tag.putInt("TargetY", this.targetPos.getY());
            tag.putInt("TargetZ", this.targetPos.getZ());
        } else {
            tag.putBoolean("HasTarget", false);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        this.items.clear();
        if (tag.getInt("LayoutVersion") >= LAYOUT_VERSION) {
            ContainerHelper.loadAllItems(tag, this.items);
        } else {
            migrateLegacyInventory(tag);
        }
        this.storedFe = Math.max(0L, tag.getLong("fe"));
        this.stationName = tag.getString("StationName");
        this.autoReturn = tag.getBoolean("AutoReturn");
        this.energyPriority = EnergyPriority.fromOrdinal(tag.getInt("EnergyPriority"));
        this.statusKey = tag.contains("StatusKey") ? tag.getString("StatusKey") : "status.trera.ready";
        targetDimension = tag.getString("TargetDimension");
        if (tag.getBoolean("HasTarget")) {
            this.targetPos = new BlockPos(tag.getInt("TargetX"), tag.getInt("TargetY"), tag.getInt("TargetZ"));
        } else {
            this.targetPos = null;
        }
        this.upgradesDirty = true;
    }

    private void migrateLegacyInventory(CompoundTag tag) {
        int legacySize = legacyTotalSlots();
        NonNullList<ItemStack> legacy = NonNullList.withSize(legacySize, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, legacy);
        for (int oldSlot = 0; oldSlot < legacySize; oldSlot++) {
            ItemStack stack = legacy.get(oldSlot);
            if (stack.isEmpty()) {
                continue;
            }
            int mapped = remapLegacySlot(oldSlot);
            if (mapped >= 0 && mapped < this.items.size()) {
                this.items.set(mapped, stack);
            }
        }
    }
}
