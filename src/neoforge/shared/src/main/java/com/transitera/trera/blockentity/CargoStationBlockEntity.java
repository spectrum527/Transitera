package com.transitera.trera.blockentity;

import com.transitera.trera.TreraRegistries;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.DroneStationLayout;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.RfChipTier;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import com.transitera.trera.menu.CargoStationMenu;
import com.transitera.trera.network.StationSyncPayload;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.platform.TreraNbt;
import com.transitera.trera.world.BatteryBays;
import com.transitera.trera.world.DroneLinks;
import com.transitera.trera.world.EnergyStationPort;
import com.transitera.trera.world.LevelWaterGrid;
import com.transitera.trera.world.LogisticsLevelManager;
import com.transitera.trera.world.LogisticsSavedData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Cargo Station block entity ({@code trera:cargo_station}) managing RF chip range enforcement,
 * 6 physical drone landing bays (with roof rendering sync), atomic target bay reservation,
 * target-side auto-return parking, and FE/battery dispatch payment.
 * <p>
 * 2-zone slot layout (matches {@code docs/GUI_LAYOUT.md}):
 * <ul>
 *   <li>{@code 0..26}: 27-slot Outbound Area (3x9, left)</li>
 *   <li>{@code 27..53}: 27-slot Storage Area (3x9, right)</li>
 *   <li>{@code 54}: RF chip slot ({@code trera:rf_chip_1/2/3} only)</li>
 *   <li>{@code 55..60}: 6 drone landing bay slots ({@code trera:transport_drone} / {@code trera:heavy_transport_drone}, max stack 1)</li>
 *   <li>{@code 61}: single-use battery slot ({@code mhera:single_use_battery} only)</li>
 *   <li>{@code 62..65}: 4 machine upgrade slots</li>
 * </ul>
 */
public class CargoStationBlockEntity extends AbstractLogisticsStationBlockEntity {

    public static final int RF_CHIP_SLOT = TOTAL_CARGO_SLOTS; // 54
    public static final int DRONE_BAY_START = RF_CHIP_SLOT + 1; // 55
    public static final int DRONE_BAY_COUNT = LogisticsConstants.CARGO_STATION_DRONE_BAYS; // 6
    public static final int BATTERY_SLOT = DRONE_BAY_START + DRONE_BAY_COUNT; // 61
    public static final int UPGRADE_START = BATTERY_SLOT + 1; // 62
    public static final int TOTAL_SLOTS = LogisticsConstants.CARGO_STATION_MACHINE_SLOTS; // 66

    private static final int LEGACY_V1_CARGO_SLOTS = 18;
    private static final int LEGACY_V1_RF_CHIP_SLOT = 18;
    private static final int LEGACY_V1_DRONE_BAY_START = 19;
    private static final int LEGACY_V1_BATTERY_SLOT = 25;
    private static final int LEGACY_V1_UPGRADE_START = 26;
    private static final int LEGACY_V1_TOTAL_SLOTS = 30;

    /** Bay visual encoding synced to client renderer: 0 = empty, 1 = STANDARD, 2 = HEAVY. */
    public static final byte BAY_EMPTY = 0;
    public static final byte BAY_STANDARD = 1;
    public static final byte BAY_HEAVY = 2;

    private record WaitingReturnDrone(UUID transitId, VehicleKind kind) {
    }

    private final Map<Integer, WaitingReturnDrone> waitingReturnBays = new HashMap<>();
    private final byte[] clientBayKinds = new byte[DRONE_BAY_COUNT];
    private int lastReadyDroneCount = 0;

    public CargoStationBlockEntity(BlockPos pos, BlockState state) {
        this(TreraRegistries.CARGO_STATION_BE.get(), pos, state, DroneStationLayout.CARGO);
    }

    protected CargoStationBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state,
                                     DroneStationLayout layout) {
        super(type, pos, state, layout.machineSlots);
    }

    /** The inventory shape is fixed by the registered block entity type. */
    public DroneStationLayout layout() {
        return DroneStationLayout.CARGO;
    }

    @Override
    public StationType stationType() {
        return StationType.CARGO_STATION;
    }

    @Override
    public int batterySlotIndex() {
        return layout().fuel;
    }

    @Override
    public int upgradeSlotStart() {
        return layout().upgrades;
    }

    @Override
    protected void migrateLegacyInventory(int fromVersion) {
        if (fromVersion >= LAYOUT_VERSION) {
            return;
        }
        ItemStack[] snapshot = new ItemStack[LEGACY_V1_TOTAL_SLOTS];
        for (int i = 0; i < LEGACY_V1_TOTAL_SLOTS; i++) {
            snapshot[i] = items.get(i);
        }
        for (int i = 0; i < items.size(); i++) {
            items.set(i, ItemStack.EMPTY);
        }
        for (int i = 0; i < LEGACY_V1_CARGO_SLOTS; i++) {
            items.set(OUTBOUND_START + i, snapshot[i]);
        }
        items.set(layout().chip, snapshot[LEGACY_V1_RF_CHIP_SLOT]);
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            items.set(layout().bays + bay, snapshot[LEGACY_V1_DRONE_BAY_START + bay]);
        }
        items.set(layout().fuel, snapshot[LEGACY_V1_BATTERY_SLOT]);
        for (int i = 0; i < LogisticsConstants.MACHINE_UPGRADE_SLOTS; i++) {
            items.set(layout().upgrades + i, snapshot[LEGACY_V1_UPGRADE_START + i]);
        }
        recomputeVisualBays();
    }

    @Override
    public Component getDisplayName() {
        return stationName.isBlank()
                ? Component.translatable(layout() == DroneStationLayout.ENERGY
                        ? "container.trera.energy_station" : "container.trera.cargo_station")
                : Component.literal(stationName);
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new CargoStationMenu(containerId, playerInventory, this);
    }

    /** Returns the installed built-in {@link RfChipTier} in the RF socket. */
    public RfChipTier installedRfChip() {
        return RfChipTier.fromItemId(TreraNative.itemId(items.get(layout().chip)));
    }

    /**
     * Returns the open {@link RfChipSpec} for the chip installed in the RF socket,
     * supporting built-in Tiers I-III as well as SPI/datapack/config custom chips (e.g. Tier IV+).
     */
    public Optional<RfChipSpec> installedRfChipSpec() {
        ItemStack stack = items.get(layout().chip);
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        return TransiteraApi.rfChips().findByItemId(TreraNative.itemId(stack));
    }

    /** Returns the synced visual drone kind for roof landing pad {@code bay} (0=empty, 1=standard, 2=heavy). */
    public byte getClientBayKind(int bay) {
        if (bay < 0 || bay >= DRONE_BAY_COUNT) {
            return BAY_EMPTY;
        }
        return clientBayKinds[bay];
    }

    /** Returns the count of idle ready drones currently parked in bays {@code 0..5}. */
    public String readyVehicleId() {
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            if (droneKindInSlot(bay).isPresent()) {
                return droneSpecInSlot(bay).map(VehicleSpec::vehicleId).orElse("");
            }
        }
        return "";
    }

    /** Returns the first ready bay index. */
    public int countReadyDrones() {
        int count = 0;
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            if (droneKindInSlot(bay).isPresent()) {
                count++;
            }
        }
        return count;
    }

    /** Marks a landing bay as visually holding an arrived drone awaiting return energy. */
    public void setWaitingReturnBay(int bay, UUID transitId, VehicleKind kind) {
        if (bay < 0 || bay >= DRONE_BAY_COUNT || transitId == null || kind == null) {
            return;
        }
        WaitingReturnDrone existing = waitingReturnBays.get(bay);
        if (existing != null && existing.transitId().equals(transitId)) {
            return;
        }
        waitingReturnBays.put(bay, new WaitingReturnDrone(transitId, kind));
        syncVisualBaysToClient();
    }

    /** Clears the waiting-return bay record when that drone departs back to its origin. */
    public void clearWaitingReturnBay(UUID transitId) {
        if (transitId == null) {
            return;
        }
        boolean removed = waitingReturnBays.values().removeIf(w -> w.transitId().equals(transitId));
        if (removed) {
            syncVisualBaysToClient();
        }
    }

    /**
     * Parks an arriving (one-way) or returning (auto-return) drone item into {@code preferredBay}
     * or the first empty bay slot {@code 0..5}.
     */
    public boolean parkReturningOrArrivingDrone(int preferredBay, ItemStack droneStack) {
        if (droneStack.isEmpty()) {
            return false;
        }
        if (preferredBay >= 0 && preferredBay < DRONE_BAY_COUNT
                && items.get(layout().bays + preferredBay).isEmpty()) {
            items.set(layout().bays + preferredBay, droneStack.copyWithCount(1));
            onInventorySlotModified(layout().bays + preferredBay);
            return true;
        }
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            if (items.get(layout().bays + bay).isEmpty()) {
                items.set(layout().bays + bay, droneStack.copyWithCount(1));
                onInventorySlotModified(layout().bays + bay);
                return true;
            }
        }
        return false;
    }

    private Optional<VehicleSpec> droneSpecInSlot(int bay) {
        if (bay < 0 || bay >= DRONE_BAY_COUNT) {
            return Optional.empty();
        }
        ItemStack stack = items.get(layout().bays + bay);
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        return TransiteraApi.vehicles()
                .findByItemId(TreraNative.itemId(stack))
                .filter(VehicleSpec::airborne);
    }

    private Optional<VehicleKind> droneKindInSlot(int bay) {
        if (bay < 0 || bay >= DRONE_BAY_COUNT) {
            return Optional.empty();
        }
        ItemStack stack = items.get(layout().bays + bay);
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        String itemId = TreraNative.itemId(stack);
        Optional<VehicleKind> builtin = VehicleKind.fromItemId(itemId).filter(VehicleKind::isDrone);
        if (builtin.isPresent()) {
            return builtin;
        }
        return TransiteraApi.vehicles()
                .findByItemId(itemId)
                .filter(VehicleSpec::airborne)
                .map(spec -> spec.cargoSlots() > LogisticsConstants.STANDARD_DRONE_CARGO_SLOTS
                        ? VehicleKind.HEAVY_DRONE
                        : VehicleKind.STANDARD_DRONE);
    }

    private int computeDockedBayMask() {
        int mask = 0;
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            if (droneKindInSlot(bay).isPresent()) {
                mask |= (1 << bay);
            }
        }
        return mask;
    }

    private void syncDockedMaskToRegistry(ServerLevel level) {
        LogisticsSavedData data = LogisticsLevelManager.getData(level);
        BlockPos3i pos = LogisticsSavedData.toPos3i(worldPosition);
        data.stationRegistry().register(pos, stationType(), stationName, null);
        data.stationRegistry().setDockedBayMask(pos, computeDockedBayMask());
        data.setDirty();
    }

    private void recomputeVisualBays() {
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            Optional<VehicleKind> slotKind = droneKindInSlot(bay);
            if (slotKind.isPresent()) {
                clientBayKinds[bay] = slotKind.get() == VehicleKind.HEAVY_DRONE ? BAY_HEAVY : BAY_STANDARD;
            } else {
                WaitingReturnDrone waiting = waitingReturnBays.get(bay);
                if (waiting != null) {
                    clientBayKinds[bay] = waiting.kind() == VehicleKind.HEAVY_DRONE ? BAY_HEAVY : BAY_STANDARD;
                } else {
                    clientBayKinds[bay] = BAY_EMPTY;
                }
            }
        }
    }

    private void syncVisualBaysToClient() {
        recomputeVisualBays();
        setChanged();
        if (level instanceof ServerLevel serverLevel && !isRemoved()) {
            BlockState state = getBlockState();
            serverLevel.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void registerInWorld(ServerLevel level) {
        syncDockedMaskToRegistry(level);
        syncVisualBaysToClient();
    }

    @Override
    protected void onUnregisterFromWorld(ServerLevel level, LogisticsSavedData data) {
        // Safely drop any drones currently parked in WAITING_RETURN_ENERGY on our roof
        List<WaitingReturnDrone> waitingCopy = new ArrayList<>(waitingReturnBays.values());
        waitingReturnBays.clear();
        for (WaitingReturnDrone w : waitingCopy) {
            var record = data.engine().getTransit(w.transitId()).orElse(null);
            if (record == null || !com.transitera.trera.world.DroneStacks.available(level, record)) continue;
            ItemStack droneItem = com.transitera.trera.world.DroneStacks.restore(level, record);
            List<ItemStack> cargo = LogisticsLevelManager.cancelAndTakeCargo(level, w.transitId());
            if (!droneItem.isEmpty()) {
                Containers.dropItemStack(
                        level,
                        worldPosition.getX() + 0.5,
                        worldPosition.getY() + 1.0,
                        worldPosition.getZ() + 0.5,
                        droneItem
                );
            }
            for (ItemStack stack : cargo) {
                if (!stack.isEmpty()) {
                    Containers.dropItemStack(
                            level,
                            worldPosition.getX() + 0.5,
                            worldPosition.getY() + 1.0,
                            worldPosition.getZ() + 0.5,
                            stack
                    );
                }
            }
        }
    }

    @Override
    protected void tickStationLogic(ServerLevel level, boolean redstoneTriggered, boolean redstoneRisingEdge) {
        int readyNow = countReadyDrones();
        if (readyNow > lastReadyDroneCount) {
            resetDispatchCooldown();
        }
        if (redstoneTriggered && (redstoneRisingEdge || canAttemptAutoDispatch())) {
            VirtualTransitEngine.DispatchResult res = tryDispatch(level, false);
            setDispatchCooldown(res.isSuccess() ? 20 : 40);
            if (res.isSuccess()) {
                readyNow = countReadyDrones();
            }
        }
        lastReadyDroneCount = readyNow;
    }

    @Override
    public boolean handleManualDispatchWithResult(ServerLevel level) {
        VirtualTransitEngine.DispatchResult res = tryDispatch(level, true, false);
        setDispatchCooldown(res.isSuccess() ? 10 : 20);
        return res.isSuccess();
    }

    @Override
    public boolean handleRemoteDispatchWithResult(ServerLevel level) {
        VirtualTransitEngine.DispatchResult res = tryDispatch(level, true, true);
        setDispatchCooldown(res.isSuccess() ? 10 : 20);
        return res.isSuccess();
    }

    /**
     * Validates all Cargo Station dispatch conditions (RF chip, Manhattan range, target free bay,
     * ready drone, non-hybrid energy payment) and launches a drone on a stratified VTOL route.
     *
     * @param level  server level
     * @param manual {@code true} if triggered manually via GUI/API (bypasses redstone requirement)
     * @return dispatch outcome
     */
    public VirtualTransitEngine.DispatchResult tryDispatch(ServerLevel level, boolean manual) {
        return tryDispatch(level, manual, false);
    }

    /**
     * Validates all Cargo Station dispatch conditions and launches a drone, honoring open
     * {@link RfChipSpec} and {@link VehicleSpec} registrations and tagging lifecycle events with
     * {@code remoteTriggered}.
     *
     * @param level           server level
     * @param manual          {@code true} if triggered manually via GUI/API (bypasses redstone requirement)
     * @param remoteTriggered {@code true} if triggered via Operation Terminal or network API
     * @return dispatch outcome
     */
    public VirtualTransitEngine.DispatchResult tryDispatch(
            ServerLevel level,
            boolean manual,
            boolean remoteTriggered
    ) {
        return tryDispatch(level, manual, remoteTriggered, null);
    }

    /** Honor the specific vehicle selected for a network quotation. */
    public VirtualTransitEngine.DispatchResult tryDispatch(
            ServerLevel level, boolean manual, boolean remoteTriggered, String requestedVehicle
    ) {
        // A changed target, missing chip or removed drone must also release a previous fare hold.
        if (this instanceof EnergyStationPort port) port.batteries().waitForDeparture(false);
        refreshUpgrades();
        syncDockedMaskToRegistry(level);

        Optional<RfChipSpec> chipSpecOpt = installedRfChipSpec();
        if (chipSpecOpt.isEmpty()) {
            setStatusKey(DispatchFailure.NO_RF_CHIP.translationKey());
            return VirtualTransitEngine.DispatchResult.fail(DispatchFailure.NO_RF_CHIP);
        }
        RfChipSpec chipSpec = chipSpecOpt.get();
        RfChipTier legacyChip = installedRfChip();

        if (targetPos == null) {
            setStatusKey(DispatchFailure.NO_TARGET.translationKey());
            return VirtualTransitEngine.DispatchResult.fail(DispatchFailure.NO_TARGET);
        }
        BlockPos3i originPos = LogisticsSavedData.toPos3i(worldPosition);
        BlockPos3i target3i = LogisticsSavedData.toPos3i(targetPos);
        if (targetDimension.isEmpty() && originPos.equals(target3i)) {
            setStatusKey(DispatchFailure.SAME_STATION.translationKey());
            return VirtualTransitEngine.DispatchResult.fail(DispatchFailure.SAME_STATION);
        }

        boolean triggerActive = manual || isRedstoneTriggered(level);
        if (!triggerActive) {
            setStatusKey(DispatchFailure.REDSTONE_INACTIVE.translationKey());
            return VirtualTransitEngine.DispatchResult.fail(DispatchFailure.REDSTONE_INACTIVE);
        }

        // Find first ready drone parked in bays 0..5
        int readyBay = -1;
        VehicleKind droneKind = null;
        VehicleSpec droneSpec = null;
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            Optional<VehicleKind> kind = droneKindInSlot(bay);
            var candidate = droneSpecInSlot(bay);
            if (kind.isPresent() && candidate.isPresent()
                    && (requestedVehicle == null || candidate.get().vehicleId().equals(requestedVehicle))) {
                readyBay = bay;
                droneKind = kind.get();
                droneSpec = candidate.get();
                break;
            }
        }
        if (readyBay < 0 || droneKind == null || droneSpec == null) {
            setStatusKey(DispatchFailure.NO_VEHICLE.translationKey());
            return VirtualTransitEngine.DispatchResult.fail(DispatchFailure.NO_VEHICLE);
        }

        List<Integer> selected = null;
        if (layout() == DroneStationLayout.ENERGY) {
            selected = BatteryBays.select(items, droneSpec.cargoSlots(), manual);
            if (selected.isEmpty()) {
                setStatusKey(DispatchFailure.NO_BATTERY_CARGO.translationKey());
                return VirtualTransitEngine.DispatchResult.fail(DispatchFailure.NO_BATTERY_CARGO);
            }
        }

        LogisticsSavedData data = LogisticsLevelManager.getData(level);
        UUID transitId = UUID.randomUUID();
        String payload = com.transitera.trera.world.DroneStacks.capture(level, items.get(layout().bays + readyBay));
        if (payload.isEmpty()) {
            setStatusKey(DispatchFailure.INVALID_VEHICLE_FOR_STATION.translationKey());
            return VirtualTransitEngine.DispatchResult.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
        }

        VirtualTransitEngine.DroneDispatchRequest req = new VirtualTransitEngine.DroneDispatchRequest(
                transitId,
                droneKind,
                originPos,
                readyBay,
                target3i,
                autoReturn,
                true,
                legacyChip,
                upgrades,
                storedFe,
                availableSingleUseBatteries(),
                energyPriority,
                LevelWaterGrid.heightSampler(level), droneSpec.vehicleId(), payload
        );

        ServerLevel landing = DroneLinks.resolve(level, targetDimension,
                other -> LogisticsLevelManager.getData(other).stationRegistry());
        LogisticsSavedData destination = landing == null ? null : LogisticsLevelManager.getData(landing);
        VirtualTransitEngine.DispatchResult result = data.engine().dispatchDrone(req, chipSpec, remoteTriggered,
                destination == null ? null : destination.engine());
        if (!result.isSuccess()) {
            if (!manual && this instanceof EnergyStationPort port
                    && result.failure() == DispatchFailure.INSUFFICIENT_ENERGY && storedFe < port.feCapacity()) {
                port.batteries().waitForDeparture(true);
            }
            String failureKey = result.failure().translationKey();
            if (result.failure() == DispatchFailure.EVENT_CANCELLED
                    && !data.engine().lastCancellationReason().isBlank()) {
                failureKey = data.engine().lastCancellationReason();
            }
            setStatusKey(failureKey);
            return result;
        }

        // Commit energy payment
        applyPayment(result.payment());

        // Remove departing drone from its origin bay slot
        items.set(layout().bays + readyBay, ItemStack.EMPTY);
        syncDockedMaskToRegistry(level);
        syncVisualBaysToClient();

        // Load outgoing cargo up to active VehicleSpec cargo capacity (default 12 standard / 36 heavy)
        int cargoSlots = droneSpec.cargoSlots();
        List<ItemStack> cargo = selected == null
                ? loadOutgoingCargo(level, cargoSlots) : BatteryBays.take(items, selected);
        destination.setCargo(transitId, cargo);
        data.setDirty();

        setStatusKey("status.trera.dispatched");
        return result;
    }

    @Override
    protected boolean shouldDisplayActive(ServerLevel level) {
        if (layout() == DroneStationLayout.ENERGY && storedFe > 0) return true;
        return installedRfChipSpec().isPresent()
                && (storedFe > 0.0 || availableSingleUseBatteries() > 0 || !waitingReturnBays.isEmpty());
    }

    @Override
    public StationSyncPayload buildSyncPayload(ServerLevel level) {
        BlockPos3i self = LogisticsSavedData.toPos3i(worldPosition);
        Optional<RfChipSpec> chipSpec = installedRfChipSpec().map(upgrades::amplify);
        List<DroneLinks.Target> targets = DroneLinks.forSync(compatibleTargets(level), targetPos, targetDimension);
        List<StationSyncPayload.TargetInfo> infos = new ArrayList<>(targets.size());
        for (DroneLinks.Target target : targets) {
            StationEntry entry = target.entry();
            int dist = target.distance(self);
            boolean inRange = chipSpec.map(spec -> !target.dimension().isEmpty() || spec.canReach(dist)).orElse(false);
            infos.add(new StationSyncPayload.TargetInfo(
                    LogisticsSavedData.toBlockPos(entry.pos()),
                    entry.displayName(),
                    target.dimension(),
                    dist,
                    inRange,
                    entry.freeBays()
            ));
        }
        int readyDrones = countReadyDrones();
        boolean ready = chipSpec.isPresent() && readyDrones > 0;
        int maxRange = chipSpec.map(RfChipSpec::maxRange).orElse(0);
        return new StationSyncPayload(
                worldPosition,
                stationName,
                storedFe,
                getMaxFe(),
                evaluatedUpgrades.ioUpgrades(),
                evaluatedUpgrades.inputFePerTick(),
                autoReturn,
                energyPriority.ordinal(),
                targetPos != null,
                targetPos == null ? BlockPos.ZERO : targetPos,
                statusKey,
                isChunkLoaderActive(),
                ready,
                readyDrones,
                maxRange,
                targetDimension,
                infos
        );
    }

    @Override
    protected int getSlotMaxStackSize(int slot) {
        if (layout() == DroneStationLayout.ENERGY && slot >= 0 && slot < layout().chip) return 1;
        if (slot == layout().chip || (slot >= layout().bays && slot < layout().bays + DRONE_BAY_COUNT)) {
            return 1;
        }
        return super.getSlotMaxStackSize(slot);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot == layout().chip) {
            return TransiteraApi.rfChips().isRegisteredChipItem(TreraNative.itemId(stack));
        }
        if (slot >= layout().bays && slot < layout().bays + DRONE_BAY_COUNT) {
            int bay = slot - layout().bays;
            if (waitingReturnBays.containsKey(bay)) {
                return false;
            }
            if (level instanceof ServerLevel serverLevel
                    && LogisticsLevelManager.getData(serverLevel)
                            .stationRegistry()
                            .isBayReserved(LogisticsSavedData.toPos3i(worldPosition), bay)) {
                return false;
            }
            String itemId = TreraNative.itemId(stack);
            return TransiteraApi.vehicles().findByItemId(itemId).filter(VehicleSpec::airborne).isPresent()
                    || VehicleKind.fromItemId(itemId).map(VehicleKind::isDrone).orElse(false);
        }
        return super.canPlaceItem(slot, stack);
    }

    @Override
    protected void onInventorySlotModified(int slot) {
        super.onInventorySlotModified(slot);
        if (slot >= layout().bays && slot < layout().bays + DRONE_BAY_COUNT) {
            if (droneKindInSlot(slot - layout().bays).isPresent()) {
                resetDispatchCooldown();
            }
            if (level instanceof ServerLevel serverLevel) {
                syncDockedMaskToRegistry(serverLevel);
            }
            syncVisualBaysToClient();
        } else if (slot == layout().chip && installedRfChipSpec().isPresent()) {
            resetDispatchCooldown();
        }
    }

    @Override
    protected void saveClientSyncTag(CompoundTag tag) {
        recomputeVisualBays();
        for (int i = 0; i < DRONE_BAY_COUNT; i++) {
            tag.putInt("bay" + i, clientBayKinds[i]);
        }
    }

    @Override
    protected void loadClientSyncTag(CompoundTag tag) {
        for (int i = 0; i < DRONE_BAY_COUNT; i++) {
            clientBayKinds[i] = (byte) TreraNbt.getInt(tag, "bay" + i, BAY_EMPTY);
        }
    }
}
