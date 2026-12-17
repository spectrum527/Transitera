package com.transitera.trera.menu;

import com.transitera.trera.TreraRegistries;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.core.DroneStationLayout;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.world.BatteryBays;
import com.transitera.trera.world.DroneLinks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Drone station menu. Each registry entry selects its layout even for unloaded remote clients. */
public final class CargoStationMenu extends AbstractLogisticsStationMenu {

    /** Original Cargo Station slot count. The energy variant uses its own layout. */
    public static final int MACHINE_SLOTS = CargoStationBlockEntity.TOTAL_SLOTS; // 66

    /** Indices and slot coordinates shared with the two station screens. */
    public final DroneStationLayout layout;

    /** Completed batteries out of the installed units in one bank. */
    public String batteryProgress(boolean charging) {
        return BatteryBays.progress(container, charging);
    }

    @Override
    public boolean energyStation() {
        return layout == DroneStationLayout.ENERGY;
    }

    /** Server-side constructor for local interaction bound to the live {@link CargoStationBlockEntity}. */
    public CargoStationMenu(int containerId, Inventory playerInventory, CargoStationBlockEntity station) {
        this(containerId, playerInventory, station.getBlockPos(), station, station, false, null, "");
    }

    /** Server-side constructor for remote read-only access via an Operation Terminal. */
    public CargoStationMenu(
            int containerId,
            Inventory playerInventory,
            CargoStationBlockEntity station,
            BlockPos remoteCommPos,
            String remoteTerminalId
    ) {
        this(
                containerId,
                playerInventory,
                station.getBlockPos(),
                station,
                station,
                true,
                remoteCommPos,
                remoteTerminalId
        );
    }

    /** Client-side factory constructor decoding station pos and remote flags from the open buffer. */
    public CargoStationMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        this(containerId, playerInventory, decodeOpenData(buf), DroneStationLayout.CARGO);
    }

    /** Client factory for the battery-only menu type. */
    public static CargoStationMenu energy(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        return new CargoStationMenu(id, inventory, decodeOpenData(buf), DroneStationLayout.ENERGY);
    }

    private record OpenData(BlockPos pos, boolean remoteMode, String remoteTerminalId) {
    }

    private static OpenData decodeOpenData(RegistryFriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        boolean remote = buf.isReadable() && buf.readBoolean();
        String terminalId = buf.isReadable() ? buf.readUtf(64) : "";
        return new OpenData(pos, remote, terminalId);
    }

    private CargoStationMenu(int containerId, Inventory playerInventory, OpenData data, DroneStationLayout layout) {
        this(
                containerId,
                playerInventory,
                data.pos(),
                new SimpleContainer(layout.machineSlots),
                null,
                data.remoteMode(),
                null,
                data.remoteTerminalId()
        );
    }

    private CargoStationMenu(
            int containerId,
            Inventory playerInventory,
            BlockPos pos,
            Container container,
            CargoStationBlockEntity serverStation,
            boolean remoteMode,
            BlockPos remoteCommPos,
            String remoteTerminalId
    ) {
        super(
                container.getContainerSize() == DroneStationLayout.ENERGY.machineSlots
                        ? TreraRegistries.ENERGY_STATION_MENU.get() : TreraRegistries.CARGO_STATION_MENU.get(),
                containerId,
                playerInventory,
                pos,
                container,
                serverStation,
                remoteMode,
                remoteCommPos,
                remoteTerminalId
        );

        layout = container.getContainerSize() == DroneStationLayout.ENERGY.machineSlots
                ? DroneStationLayout.ENERGY : DroneStationLayout.CARGO;
        if (showsAccessPanel()) addAccessData();

        for (int index = 0; index < layout.chip; index++) {
            addSlot(createMachineSlot(container, index, layout.cargoX(index), layout.cargoY(index),
                    energyStation() ? BatteryBays::accepts : null, energyStation() ? 1 : -1));
        }

        addSlot(createMachineSlot(
                container,
                layout.chip,
                8,
                57,
                stack -> TransiteraApi.rfChips().isRegisteredChipItem(TreraNative.itemId(stack)),
                1
        ));

        for (int bay = 0; bay < CargoStationBlockEntity.DRONE_BAY_COUNT; bay++) {
            int slotIdx = layout.bays + bay;
            addSlot(createMachineSlot(
                    container,
                    slotIdx,
                    74 + bay * 18,
                    57,
                    stack -> container.canPlaceItem(slotIdx, stack) && isAirborneDroneItem(stack),
                    1
            ));
        }

        addSlot(createMachineSlot(
                container,
                layout.fuel,
                energyStation() ? 324 : 363,
                energyStation() ? 154 : 76,
                TreraNative::isSingleUseBattery,
                -1
        ));

        for (int i = 0; i < LogisticsConstants.MACHINE_UPGRADE_SLOTS; i++) {
            int slotIdx = layout.upgrades + i;
            addSlot(createMachineSlot(
                    container,
                    slotIdx,
                    layout.upgradeX(i),
                    layout.upgradeY(i),
                    stack -> TreraNative.isSupportedUpgrade(stack)
                            && DroneLinks.canInstall(container, layout.upgrades, slotIdx,
                                    stack, TreraNative.itemId(stack), true),
                    -1
            ));
        }

        addPlayerInventorySlots(playerInventory);
    }

    @Override
    protected int machineSlotCount() {
        return layout.machineSlots;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (isRemoteMode()) {
            return ItemStack.EMPTY;
        }
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        int outboundEnd = layout.zoneSize;
        if (index >= layout.machineSlots && energyStation() && BatteryBays.accepts(stack)) {
            // Empty batteries stack in the player's inventory. Never merge them inside a charging socket.
            int before = stack.getCount();
            for (int i = 0; i < layout.zoneSize && !stack.isEmpty(); i++) {
                Slot socket = slots.get(i);
                if (!socket.hasItem() && socket.mayPlace(stack)) socket.set(stack.split(1));
            }
            if (stack.getCount() == before) return ItemStack.EMPTY;
        } else if (index < layout.machineSlots) {
            if (!moveItemStackTo(stack, layout.machineSlots, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            String id = TreraNative.itemId(stack);
            if (TransiteraApi.rfChips().isRegisteredChipItem(id)) {
                if (!moveItemStackTo(stack, layout.chip, layout.chip + 1, false)
                        && !moveItemStackTo(stack, 0, outboundEnd, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (isAirborneDroneItem(stack)) {
                int bayEnd = layout.bays + CargoStationBlockEntity.DRONE_BAY_COUNT;
                if (!moveItemStackTo(stack, layout.bays, bayEnd, false)
                        && !moveItemStackTo(stack, 0, outboundEnd, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (TreraNative.isSingleUseBattery(stack)) {
                if (!moveItemStackTo(stack, layout.fuel, layout.fuel + 1, false)
                        && !moveItemStackTo(stack, 0, outboundEnd, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (TreraNative.isSupportedUpgrade(stack)) {
                if (!moveItemStackTo(stack, layout.upgrades, layout.machineSlots, false)
                        && (UpgradeSummary.isDroneUpgrade(id)
                            || !moveItemStackTo(stack, 0, outboundEnd, false))) {
                    return ItemStack.EMPTY;
                }
            } else if (!moveItemStackTo(stack, 0, outboundEnd, false)) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }

    private static boolean isAirborneDroneItem(ItemStack stack) {
        String id = TreraNative.itemId(stack);
        return TransiteraApi.vehicles().findByItemId(id).filter(VehicleSpec::airborne).isPresent()
                || VehicleKind.fromItemId(id).map(VehicleKind::isDrone).orElse(false);
    }
}
