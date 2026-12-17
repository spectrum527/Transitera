package com.transitera.trera.forge.gui;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.core.DroneStationLayout;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.forge.block.CargoStationBlockEntity;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.world.BatteryBays;
import com.transitera.trera.world.DroneLinks;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Drone station menu. Each registry entry selects its layout even for unloaded remote clients. */
public class CargoStationMenu extends AbstractStationMenu {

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

    /** Client constructor invoked by {@code IForgeMenuType}. */
    public CargoStationMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        this(
                containerId,
                playerInventory,
                readExtraData(extraData),
                createClientContainer(DroneStationLayout.CARGO),
                null
        );
    }

    /** Client factory for the battery-only menu type. */
    public static CargoStationMenu energy(int id, Inventory inventory, FriendlyByteBuf buf) {
        return new CargoStationMenu(id, inventory, readExtraData(buf),
                createClientContainer(DroneStationLayout.ENERGY), null);
    }

    /** Server constructor for local proximity access. */
    public CargoStationMenu(int containerId, Inventory playerInventory, CargoStationBlockEntity blockEntity) {
        this(
                containerId,
                playerInventory,
                new OpenParams(blockEntity.getBlockPos(), false, BlockPos.ZERO, ""),
                blockEntity,
                blockEntity
        );
    }

    /** Server constructor for remote read-only Operation Terminal access. */
    public CargoStationMenu(
            int containerId,
            Inventory playerInventory,
            CargoStationBlockEntity blockEntity,
            BlockPos remoteCommPos,
            String remoteTerminalId
    ) {
        this(
                containerId,
                playerInventory,
                new OpenParams(blockEntity.getBlockPos(), true, remoteCommPos, remoteTerminalId),
                blockEntity,
                blockEntity
        );
    }

    private record OpenParams(BlockPos pos, boolean remoteMode, BlockPos remoteCommPos, String remoteTerminalId) {
    }

    private static OpenParams readExtraData(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        boolean remote = buf.isReadable() && buf.readBoolean();
        BlockPos commPos = (remote && buf.isReadable()) ? buf.readBlockPos() : BlockPos.ZERO;
        String terminalId = (remote && buf.isReadable()) ? buf.readUtf(64) : "";
        return new OpenParams(pos, remote, commPos, terminalId);
    }

    private CargoStationMenu(
            int containerId,
            Inventory playerInventory,
            OpenParams params,
            Container container,
            @Nullable CargoStationBlockEntity serverBe
    ) {
        super(
                container.getContainerSize() == DroneStationLayout.ENERGY.machineSlots
                        ? TreraRegistries.ENERGY_STATION_MENU.get() : TreraRegistries.CARGO_STATION_MENU.get(),
                containerId,
                playerInventory,
                params.pos(),
                container,
                serverBe,
                params.remoteMode(),
                params.remoteCommPos(),
                params.remoteTerminalId()
        );

        layout = container.getContainerSize() == DroneStationLayout.ENERGY.machineSlots
                ? DroneStationLayout.ENERGY : DroneStationLayout.CARGO;
        if (showsAccessPanel()) addAccessData();

        for (int index = 0; index < layout.chip; index++) {
            addSlot(new StationSlot(container, index, layout.cargoX(index), layout.cargoY(index),
                    energyStation() ? 1 : -1));
        }

        addSlot(new StationSlot(container, layout.chip, 8, 57, 1));

        for (int bay = 0; bay < CargoStationBlockEntity.DRONE_BAY_COUNT; bay++) {
            addSlot(new StationSlot(
                    container,
                    layout.bays + bay,
                    74 + bay * 18,
                    57,
                    1
            ));
        }

        addSlot(new StationSlot(
                container,
                layout.fuel,
                energyStation() ? 324 : 363,
                energyStation() ? 154 : 76,
                LogisticsConstants.SINGLE_USE_BATTERY_STACK_LIMIT
        ));

        for (int i = 0; i < LogisticsConstants.MACHINE_UPGRADE_SLOTS; i++) {
            addSlot(new StationSlot(
                    container,
                    layout.upgrades + i,
                    layout.upgradeX(i),
                    layout.upgradeY(i),
                    -1
            ));
        }

        addPlayerInventorySlots(playerInventory);
    }

    @Override
    protected int machineSlotCount() {
        return layout.machineSlots;
    }

    private static Container createClientContainer(DroneStationLayout layout) {
        return new SimpleContainer(layout.machineSlots) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                if (slot >= 0 && slot < layout.chip) {
                    return layout != DroneStationLayout.ENERGY || BatteryBays.accepts(stack);
                }
                String id = TreraCoords.itemId(stack);
                if (slot == layout.chip) {
                    return TransiteraApi.rfChips().isRegisteredChipItem(id);
                }
                if (slot >= layout.bays
                        && slot < layout.bays + CargoStationBlockEntity.DRONE_BAY_COUNT) {
                    return isRegisteredDroneItem(id);
                }
                if (slot == layout.fuel) {
                    return TreraCoords.isSingleUseBattery(stack);
                }
                if (slot >= layout.upgrades && slot < layout.machineSlots) {
                    return UpgradeSummary.isSupportedUpgrade(TreraCoords.itemId(stack))
                            && DroneLinks.canInstall(this, layout.upgrades, slot,
                                    stack, TreraCoords.itemId(stack), true);
                }
                return false;
            }
        };
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (this.remoteMode) {
            return ItemStack.EMPTY;
        }
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();

        if (index >= layout.machineSlots && energyStation() && BatteryBays.accepts(stack)) {
            // Empty batteries stack in the player's inventory. Never merge them inside a charging socket.
            int before = stack.getCount();
            for (int i = 0; i < layout.zoneSize && !stack.isEmpty(); i++) {
                Slot socket = slots.get(i);
                if (!socket.hasItem() && socket.mayPlace(stack)) socket.set(stack.split(1));
            }
            if (stack.getCount() == before) return ItemStack.EMPTY;
        } else if (index < layout.machineSlots) {
            if (!moveItemStackTo(stack, layout.machineSlots, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            String id = TreraCoords.itemId(stack);
            boolean moved = false;
            if (TransiteraApi.rfChips().isRegisteredChipItem(id)) {
                moved = moveItemStackTo(stack, layout.chip, layout.chip + 1, false);
            } else if (isRegisteredDroneItem(id)) {
                moved = moveItemStackTo(
                        stack,
                        layout.bays,
                        layout.bays + CargoStationBlockEntity.DRONE_BAY_COUNT,
                        false
                );
            } else if (TreraCoords.isSingleUseBattery(stack)) {
                moved = moveItemStackTo(stack, layout.fuel, layout.fuel + 1, false);
            } else if (UpgradeSummary.isSupportedUpgrade(id)) {
                moved = moveItemStackTo(stack, layout.upgrades, layout.machineSlots, false);
                if (!moved && UpgradeSummary.isDroneUpgrade(id)) {
                    return ItemStack.EMPTY;
                }
            }
            // Fallback is limited to the outbound bank and respects its item filter.
            if (!moved && !moveItemStackTo(
                    stack,
                    0,
                    layout.zoneSize,
                    false
            )) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }

    private static boolean isRegisteredDroneItem(String id) {
        if (LogisticsConstants.TRANSPORT_DRONE_ID.equals(id)
                || LogisticsConstants.HEAVY_TRANSPORT_DRONE_ID.equals(id)) {
            return true;
        }
        return TransiteraApi.vehicles().findByItemId(id).filter(VehicleSpec::airborne).isPresent();
    }
}
