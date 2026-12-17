package com.transitera.trera.forge.block;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.network.TransitStatusView;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.DroneStationLayout;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.RfChipTier;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.forge.gui.CargoStationMenu;
import com.transitera.trera.forge.network.S2CStationSyncPacket;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.forge.world.LogisticsLevelManager;
import com.transitera.trera.world.BatteryBays;
import com.transitera.trera.world.DroneLinks;
import com.transitera.trera.world.EnergyStationPort;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * Block entity for {@link CargoStationBlock} ({@code trera:cargo_station}).
 * <p>
 * 2-Zone slot layout matching {@code docs/GUI_LAYOUT.md}:
 * <ul>
 *   <li>{@code 0..26}: 27-slot Outbound Area (pending shipment)</li>
 *   <li>{@code 27..53}: 27-slot Storage Area (received cargo)</li>
 *   <li>{@code 54}: RF chip slot ({@code trera:rf_chip_1/2/3})</li>
 *   <li>{@code 55..60}: 6 drone bay slots ({@code trera:transport_drone} / {@code trera:heavy_transport_drone}, max stack 1)</li>
 *   <li>{@code 61}: dedicated {@code mhera:single_use_battery} slot</li>
 *   <li>{@code 62..65}: 4 machine upgrade slots</li>
 * </ul>
 */
public class CargoStationBlockEntity extends AbstractLogisticsStationBlockEntity {

    public static final int SLOT_OUTBOUND_START = LogisticsConstants.STATION_OUTBOUND_START; // 0
    public static final int SLOT_OUTBOUND_COUNT = LogisticsConstants.STATION_OUTBOUND_SLOTS; // 27
    public static final int SLOT_STORAGE_START = LogisticsConstants.STATION_STORAGE_START; // 27
    public static final int SLOT_STORAGE_COUNT = LogisticsConstants.STATION_STORAGE_SLOTS; // 27
    public static final int SLOT_CARGO_START = 0;
    public static final int SLOT_CARGO_COUNT = LogisticsConstants.STATION_TOTAL_CARGO_SLOTS; // 54
    public static final int SLOT_RF_CHIP = 54;
    public static final int SLOT_DRONE_BAY_START = 55;
    public static final int DRONE_BAY_COUNT = LogisticsConstants.CARGO_STATION_DRONE_BAYS; // 6
    public static final int SLOT_BATTERY = 61;
    public static final int SLOT_UPGRADE_START = 62;
    public static final int TOTAL_SLOTS = LogisticsConstants.CARGO_STATION_MACHINE_SLOTS; // 66

    private static final int LEGACY_TOTAL_SLOTS = 30;
    private static final int LEGACY_CARGO_COUNT = 18;
    private static final int LEGACY_SLOT_RF_CHIP = 18;
    private static final int LEGACY_SLOT_DRONE_BAY_START = 19;
    private static final int LEGACY_SLOT_BATTERY = 25;
    private static final int LEGACY_SLOT_UPGRADE_START = 26;

    /** Client-synced drone visual state per bay (0=empty, 1=standard, 2=heavy) for {@code CargoStationRenderer}. */
    private final byte[] clientBayRenderKinds = new byte[DRONE_BAY_COUNT];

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
    public int cargoSlotCount() {
        return layout().chip;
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
        if (legacySlot == LEGACY_SLOT_RF_CHIP) {
            return layout().chip;
        }
        if (legacySlot >= LEGACY_SLOT_DRONE_BAY_START
                && legacySlot < LEGACY_SLOT_DRONE_BAY_START + DRONE_BAY_COUNT) {
            return layout().bays + (legacySlot - LEGACY_SLOT_DRONE_BAY_START);
        }
        if (legacySlot == LEGACY_SLOT_BATTERY) {
            return layout().fuel;
        }
        if (legacySlot >= LEGACY_SLOT_UPGRADE_START
                && legacySlot < LEGACY_SLOT_UPGRADE_START + LogisticsConstants.MACHINE_UPGRADE_SLOTS) {
            return layout().upgrades + (legacySlot - LEGACY_SLOT_UPGRADE_START);
        }
        return -1;
    }

    @Override
    public int batterySlotIndex() {
        return layout().fuel;
    }

    @Override
    public int upgradeStartIndex() {
        return layout().upgrades;
    }

    @Override
    protected BooleanProperty activeProperty() {
        return CargoStationBlock.ACTIVE;
    }

    /** Returns the installed built-in {@link RfChipTier} in the RF chip slot, or {@link RfChipTier#NONE}. */
    public RfChipTier getRfChipTier() {
        return RfChipTier.fromItemId(TreraCoords.itemId(this.items.get(layout().chip)));
    }

    /** Returns the active open {@link RfChipSpec} installed in the RF chip slot (including addon Tier IV+ chips). */
    public Optional<RfChipSpec> getRfChipSpec() {
        return TransiteraApi.rfChips().findByItemId(TreraCoords.itemId(this.items.get(layout().chip)));
    }

    /**
     * Returns the {@link VehicleKind} parked in {@code bayIndex} ({@code 0..5}),
     * or {@code null} if that bay is empty. Works on both client (via synced bay array) and server.
     */
    @Nullable
    public VehicleKind getBayDroneKind(int bayIndex) {
        if (bayIndex < 0 || bayIndex >= DRONE_BAY_COUNT) {
            return null;
        }
        if (this.level != null && this.level.isClientSide) {
            return switch (this.clientBayRenderKinds[bayIndex]) {
                case 1 -> VehicleKind.STANDARD_DRONE;
                case 2 -> VehicleKind.HEAVY_DRONE;
                default -> null;
            };
        }
        String itemId = TreraCoords.itemId(this.items.get(layout().bays + bayIndex));
        return VehicleKind.fromItemId(itemId).filter(VehicleKind::isDrone).orElseGet(() ->
                TransiteraApi.vehicles().findByItemId(itemId).filter(VehicleSpec::airborne)
                        .map(spec -> spec.cargoSlots() > LogisticsConstants.STANDARD_DRONE_CARGO_SLOTS
                                ? VehicleKind.HEAVY_DRONE : VehicleKind.STANDARD_DRONE).orElse(null));
    }

    /** Computes the 6-bit mask of physically docked drones across bays {@code 0..5}. */
    public int getDockedBayMask() {
        int mask = 0;
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            ItemStack stack = this.items.get(layout().bays + bay);
            if (!stack.isEmpty() && isDroneItem(stack)) {
                mask |= (1 << bay);
            }
        }
        return mask;
    }

    /** Returns the first ready drone's catalog ID, or an empty string for an empty station. */
    public String readyVehicleId() {
        int bay = findReadyDroneBay();
        if (bay < 0) {
            return "";
        }
        return TransiteraApi.vehicles().findByItemId(TreraCoords.itemId(items.get(layout().bays + bay)))
                .map(VehicleSpec::vehicleId).orElse("");
    }

    /** Returns the first ready bay index. */
    public int findReadyDroneBay() {
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            ItemStack stack = this.items.get(layout().bays + bay);
            if (!stack.isEmpty() && isDroneItem(stack)) {
                return bay;
            }
        }
        return -1;
    }

    /**
     * Docks an arriving or returning drone into {@code preferredBay} if empty, else the first free
     * bay {@code 0..5}, dropping the drone item on top of the station only if all 6 bays were filled manually.
     */
    public void dockReturnedDrone(ServerLevel level, VehicleKind kind, int preferredBay) {
        ItemStack droneItem = new ItemStack(
                kind == VehicleKind.HEAVY_DRONE
                        ? TreraRegistries.HEAVY_TRANSPORT_DRONE_ITEM.get()
                        : TreraRegistries.TRANSPORT_DRONE_ITEM.get()
        );
        dockReturnedDrone(level, droneItem, preferredBay);
    }

    /** Dock the exact item removed from the origin, including addon state. */
    public void dockReturnedDrone(ServerLevel level, ItemStack droneItem, int preferredBay) {
        int targetBay = -1;
        if (preferredBay >= 0 && preferredBay < DRONE_BAY_COUNT
                && this.items.get(layout().bays + preferredBay).isEmpty()) {
            targetBay = preferredBay;
        } else {
            for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
                if (this.items.get(layout().bays + bay).isEmpty()) {
                    targetBay = bay;
                    break;
                }
            }
        }

        if (targetBay >= 0) {
            this.items.set(layout().bays + targetBay, droneItem);
            syncBayStateAndVisuals(level);
            setStatusKey("status.trera.docked");
        } else {
            Containers.dropItemStack(
                    level,
                    this.worldPosition.getX() + 0.5,
                    this.worldPosition.getY() + 1.15,
                    this.worldPosition.getZ() + 0.5,
                    droneItem
            );
        }
        this.dispatchCooldown = 25;
        setChanged();
    }

    @Override
    public void syncRegistry(ServerLevel level) {
        BlockPos3i core = TreraCoords.toCore(this.worldPosition);
        LogisticsLevelManager.stations(level).register(
                core,
                stationType(),
                this.stationName,
                null
        );
        LogisticsLevelManager.stations(level).setDockedBayMask(core, getDockedBayMask());
        LogisticsLevelManager.data(level).setDirty();
    }

    private void syncBayStateAndVisuals(ServerLevel level) {
        syncRegistry(level);
        refreshClientBayBytes();
        level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private void refreshClientBayBytes() {
        for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
            String id = TreraCoords.itemId(this.items.get(layout().bays + bay));
            if (LogisticsConstants.TRANSPORT_DRONE_ID.equals(id)) {
                this.clientBayRenderKinds[bay] = 1;
            } else if (LogisticsConstants.HEAVY_TRANSPORT_DRONE_ID.equals(id)) {
                this.clientBayRenderKinds[bay] = 2;
            } else {
                this.clientBayRenderKinds[bay] = 0;
            }
        }
    }

    @Override
    protected void onSlotChanged(int slot) {
        super.onSlotChanged(slot);
        if (slot == layout().chip && getRfChipSpec().isPresent()) {
            this.dispatchCooldown = 0;
        }
        if (slot >= layout().bays && slot < layout().bays + DRONE_BAY_COUNT) {
            if (!this.items.get(slot).isEmpty() && isDroneItem(this.items.get(slot))) {
                this.dispatchCooldown = 0;
            }
            refreshClientBayBytes();
            if (this.level instanceof ServerLevel serverLevel) {
                syncBayStateAndVisuals(serverLevel);
            }
        }
    }

    @Override
    protected int getSlotMaxStackSize(int slot, ItemStack stack) {
        if (layout() == DroneStationLayout.ENERGY && slot >= 0 && slot < layout().chip) return 1;
        if (slot == layout().chip || (slot >= layout().bays && slot < layout().bays + DRONE_BAY_COUNT)) {
            return 1;
        }
        return super.getSlotMaxStackSize(slot, stack);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (slot == layout().chip) {
            return TransiteraApi.rfChips().isRegisteredChipItem(TreraCoords.itemId(stack));
        }
        if (slot >= layout().bays && slot < layout().bays + DRONE_BAY_COUNT) {
            if (!isDroneItem(stack)) {
                return false;
            }
            if (this.level instanceof ServerLevel serverLevel) {
                int bayIndex = slot - layout().bays;
                if (LogisticsLevelManager.stations(serverLevel).isBayReserved(TreraCoords.toCore(this.worldPosition), bayIndex)) {
                    return false;
                }
            }
            return true;
        }
        return super.canPlaceItem(slot, stack);
    }

    @Override
    protected void tickStation(ServerLevel level, long gameTime, boolean redstoneTriggered) {
        boolean active = (layout() == DroneStationLayout.ENERGY && storedFe > 0)
                || isChunkLoaderActive()
                || getRfChipSpec().isPresent()
                || hasActiveDroneTransit(level);
        setActiveBlockState(level, active);

        if (redstoneTriggered && this.dispatchCooldown <= 0) {
            if (!tryDispatch(level, false)) {
                this.dispatchCooldown = 20;
            }
        }
    }

    @Override
    public boolean tryDispatch(ServerLevel level, boolean manualTrigger, boolean remoteTriggered) {
        return dispatchDroneInternal(level, manualTrigger, remoteTriggered, this.targetPos, this.targetDimension, this.autoReturn, null).success();
    }

    @Override
    public NetworkDispatchOutcome dispatchForNetwork(ServerLevel level, NetworkDispatchRequest request) {
        BlockPos resolvedTarget = request.targetPos() != null
                ? TreraCoords.toMc(request.targetPos())
                : this.targetPos;
        boolean resolvedAutoReturn = request.autoReturn() != null
                ? request.autoReturn()
                : this.autoReturn;
        return dispatchDroneInternal(
                level,
                request.ignoreRedstone(),
                request.remoteTriggered(),
                resolvedTarget,
                request.targetPos() == null ? this.targetDimension : "",
                resolvedAutoReturn,
                request.vehicleId()
        );
    }

    private NetworkDispatchOutcome dispatchDroneInternal(
            ServerLevel level,
            boolean manualTrigger,
            boolean remoteTriggered,
            @Nullable BlockPos effectiveTargetPos,
            String dimension,
            boolean effectiveAutoReturn,
            @Nullable String preferredVehicleId
    ) {
        // A changed target, missing chip or removed drone must also release a previous fare hold.
        if (this instanceof EnergyStationPort port) port.batteries().waitForDeparture(false);
        refreshUpgradesIfNeeded();
        syncRegistry(level);

        boolean triggered = manualTrigger
                || this.upgrades.isRedstoneTriggered(level.hasNeighborSignal(this.worldPosition));
        if (!triggered) {
            setStatusKey(DispatchFailure.REDSTONE_INACTIVE.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.REDSTONE_INACTIVE);
        }

        Optional<RfChipSpec> chipSpecOpt = getRfChipSpec();
        if (chipSpecOpt.isEmpty()) {
            setStatusKey(DispatchFailure.NO_RF_CHIP.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.NO_RF_CHIP);
        }
        RfChipSpec chipSpec = chipSpecOpt.get();

        int bay = findReadyDroneBay(preferredVehicleId);
        if (bay < 0) {
            setStatusKey(DispatchFailure.NO_VEHICLE.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.NO_VEHICLE);
        }

        String bayItemId = TreraCoords.itemId(this.items.get(layout().bays + bay));
        VehicleSpec vehicleSpec = TransiteraApi.vehicles().findByItemId(bayItemId).orElse(null);
        VehicleKind kind = getBayDroneKind(bay);
        String payload = com.transitera.trera.world.DroneStacks.capture(level, items.get(layout().bays + bay));
        if (vehicleSpec == null || kind == null || payload.isEmpty()) {
            setStatusKey(DispatchFailure.INVALID_VEHICLE_FOR_STATION.translationKey());
            return NetworkDispatchOutcome.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
        }
        int cargoSlots = vehicleSpec.cargoSlots();

        List<Integer> selected = null;
        if (layout() == DroneStationLayout.ENERGY) {
            selected = BatteryBays.select(items, cargoSlots, manualTrigger);
            if (selected.isEmpty()) {
                setStatusKey(DispatchFailure.NO_BATTERY_CARGO.translationKey());
                return NetworkDispatchOutcome.fail(DispatchFailure.NO_BATTERY_CARGO);
            }
        }

        BlockPos3i originCore = TreraCoords.toCore(this.worldPosition);
        BlockPos3i targetCore = effectiveTargetPos == null ? null : TreraCoords.toCore(effectiveTargetPos);

        VirtualTransitEngine.DroneDispatchRequest request = new VirtualTransitEngine.DroneDispatchRequest(
                null,
                kind,
                originCore,
                bay,
                targetCore,
                effectiveAutoReturn,
                true,
                getRfChipTier(),
                this.upgrades,
                this.storedFe,
                getBatteryCount(),
                this.energyPriority,
                LogisticsLevelManager.heightSampler(level), vehicleSpec.vehicleId(), payload
        );

        VirtualTransitEngine engine = LogisticsLevelManager.engine(level);
        ServerLevel landing = DroneLinks.resolve(level, dimension, LogisticsLevelManager::stations);
        VirtualTransitEngine.DispatchResult result = engine.dispatchDrone(request, chipSpec, remoteTriggered,
                landing == null ? null : LogisticsLevelManager.engine(landing));
        if (!result.isSuccess()) {
            if (!manualTrigger && this instanceof EnergyStationPort port
                    && result.failure() == DispatchFailure.INSUFFICIENT_ENERGY && storedFe < port.feCapacity()) {
                port.batteries().waitForDeparture(true);
            }
            String failureKey = result.failure().translationKey();
            if (result.failure() == DispatchFailure.EVENT_CANCELLED && !engine.lastCancellationReason().isBlank()) {
                failureKey = engine.lastCancellationReason();
            }
            setStatusKey(failureKey);
            return NetworkDispatchOutcome.fail(result.failure(), failureKey, engine.lastCancellationReason());
        }

        // Debit origin energy, consume drone from bay slot, load cargo up to drone capacity, and launch
        debitPayment(result.payment());
        this.items.set(layout().bays + bay, ItemStack.EMPTY);
        syncBayStateAndVisuals(level);

        List<ItemStack> cargo;
        if (selected != null) {
            cargo = BatteryBays.take(items, selected);
        } else {
            SimpleContainer droneHold = new SimpleContainer(cargoSlots);
            loadOutgoingCargoInto(level, droneHold, cargoSlots);
            cargo = new ArrayList<>();
            for (int i = 0; i < droneHold.getContainerSize(); i++) {
                ItemStack stack = droneHold.getItem(i);
                if (!stack.isEmpty()) {
                    cargo.add(stack.copy());
                }
            }
        }
        LogisticsLevelManager.bindDispatchedDrone(level, landing, result.transit(), cargo);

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

    private int findReadyDroneBay(@Nullable String preferredVehicleId) {
        if (preferredVehicleId != null && !preferredVehicleId.isBlank()) {
            for (int bay = 0; bay < DRONE_BAY_COUNT; bay++) {
                ItemStack stack = this.items.get(layout().bays + bay);
                if (!stack.isEmpty() && isDroneItem(stack)) {
                    String itemId = TreraCoords.itemId(stack);
                    Optional<VehicleSpec> spec = TransiteraApi.vehicles().findByItemId(itemId);
                    if (spec.isPresent() && spec.get().vehicleId().equalsIgnoreCase(preferredVehicleId)) {
                        return bay;
                    }
                }
            }
            return -1;
        }
        return findReadyDroneBay();
    }

    private boolean hasActiveDroneTransit(ServerLevel level) {
        BlockPos3i core = TreraCoords.toCore(this.worldPosition);
        for (TransitRecord rec : LogisticsLevelManager.activeTransits(level)) {
            if (rec.vehicleKind().isDrone()
                    && (rec.originPos().equals(core) || rec.targetPos().equals(core))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public S2CStationSyncPacket buildSyncPacket(ServerLevel level) {
        refreshUpgradesIfNeeded();
        int rfTierIndex = getRfChipSpec().map(RfChipSpec::tierIndex).orElse(0);
        boolean droneReady = findReadyDroneBay() >= 0;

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
                droneReady,
                false,
                false,
                rfTierIndex,
                getRfChipSpec().map(upgrades::amplify).map(RfChipSpec::maxRange).orElse(0),
                targetDimension,
                this.statusKey,
                buildTargetSummaries(level)
        );
    }

    // --- Client Roof Renderer Sync ---

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        refreshClientBayBytes();
        tag.putByteArray("BayKinds", this.clientBayRenderKinds.clone());
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag) {
        if (tag.contains("BayKinds")) {
            byte[] incoming = tag.getByteArray("BayKinds");
            for (int i = 0; i < DRONE_BAY_COUNT; i++) {
                this.clientBayRenderKinds[i] = i < incoming.length ? incoming[i] : 0;
            }
        }
    }

    @Override
    @Nullable
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        CompoundTag tag = pkt.getTag();
        if (tag != null) {
            handleUpdateTag(tag);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains("BayKinds")) {
            handleUpdateTag(tag);
        } else {
            refreshClientBayBytes();
        }
    }

    private static boolean isDroneItem(ItemStack stack) {
        String id = TreraCoords.itemId(stack);
        if (LogisticsConstants.TRANSPORT_DRONE_ID.equals(id)
                || LogisticsConstants.HEAVY_TRANSPORT_DRONE_ID.equals(id)) {
            return true;
        }
        return TransiteraApi.vehicles().findByItemId(id).filter(VehicleSpec::airborne).isPresent();
    }

    @Override
    public Component getDisplayName() {
        return this.stationName.isBlank()
                ? Component.translatable(layout() == DroneStationLayout.ENERGY
                        ? "container.trera.energy_station" : "container.trera.cargo_station")
                : Component.literal(this.stationName);
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new CargoStationMenu(containerId, playerInventory, this);
    }
}
