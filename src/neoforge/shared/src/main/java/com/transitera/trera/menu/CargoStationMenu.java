package com.transitera.trera.menu;

import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.world.DroneLinks;
import com.transitera.trera.TreraRegistries;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.platform.TreraNative;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Container menu for {@code trera:cargo_station} matching {@code docs/GUI_LAYOUT.md} section 4:
 * <ul>
 *   <li>{@code 0..26}: 3x9 Outbound Area at {@code (8 + col*18, 87 + row*18)}</li>
 *   <li>{@code 27..53}: 3x9 Storage Area at {@code (190 + col*18, 87 + row*18)}</li>
 *   <li>{@code 54}: RF Chip slot at {@code (8, 57)}</li>
 *   <li>{@code 55..60}: 6 Drone Bay slots at {@code (74 + bay*18, 57)}</li>
 *   <li>{@code 61}: Single-Use Battery slot at {@code (363, 76)}</li>
 *   <li>{@code 62..65}: 4 Machine Upgrade slots at {@code (363, 102/120/138/156)}</li>
 *   <li>{@code 66..92}: Player Inventory (3x9 at {@code x = 99 + col*18, y = 153 + row*18})</li>
 *   <li>{@code 93..101}: Player Hotbar (1x9 at {@code x = 99 + col*18, y = 211})</li>
 * </ul>
 */
public final class CargoStationMenu extends AbstractLogisticsStationMenu {

    public static final int MACHINE_SLOTS = CargoStationBlockEntity.TOTAL_SLOTS; // 66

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
        this(containerId, playerInventory, decodeOpenData(buf));
    }

    private record OpenData(BlockPos pos, boolean remoteMode, String remoteTerminalId) {
    }

    private static OpenData decodeOpenData(RegistryFriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        boolean remote = buf.isReadable() && buf.readBoolean();
        String terminalId = buf.isReadable() ? buf.readUtf(64) : "";
        return new OpenData(pos, remote, terminalId);
    }

    private CargoStationMenu(int containerId, Inventory playerInventory, OpenData data) {
        this(
                containerId,
                playerInventory,
                data.pos(),
                new SimpleContainer(MACHINE_SLOTS),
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
                TreraRegistries.CARGO_STATION_MENU.get(),
                containerId,
                playerInventory,
                pos,
                container,
                serverStation,
                remoteMode,
                remoteCommPos,
                remoteTerminalId
        );

        // 0..26: Outbound Area (3x9) at (8 + col*18, 87 + row*18)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int idx = CargoStationBlockEntity.OUTBOUND_START + row * 9 + col;
                addSlot(createMachineSlot(container, idx, 8 + col * 18, 87 + row * 18, null, -1));
            }
        }

        // 27..53: Storage Area (3x9) at (190 + col*18, 87 + row*18)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int idx = CargoStationBlockEntity.STORAGE_START + row * 9 + col;
                addSlot(createMachineSlot(container, idx, 190 + col * 18, 87 + row * 18, null, -1));
            }
        }

        // 54: RF Chip Slot (8, 57)
        addSlot(createMachineSlot(
                container,
                CargoStationBlockEntity.RF_CHIP_SLOT,
                8,
                57,
                stack -> TransiteraApi.rfChips().isRegisteredChipItem(TreraNative.itemId(stack)),
                1
        ));

        // 55..60: 6 Drone Bay Slots (74..164, 57)
        for (int bay = 0; bay < CargoStationBlockEntity.DRONE_BAY_COUNT; bay++) {
            int slotIdx = CargoStationBlockEntity.DRONE_BAY_START + bay;
            addSlot(createMachineSlot(
                    container,
                    slotIdx,
                    74 + bay * 18,
                    57,
                    stack -> container.canPlaceItem(slotIdx, stack) && isAirborneDroneItem(stack),
                    1
            ));
        }

        // 61: Single-Use Battery Slot (363, 76)
        addSlot(createMachineSlot(
                container,
                CargoStationBlockEntity.BATTERY_SLOT,
                363,
                76,
                TreraNative::isSingleUseBattery,
                -1
        ));

        // 62..65: Machine Upgrade Slots (363, 102..156)
        for (int i = 0; i < LogisticsConstants.MACHINE_UPGRADE_SLOTS; i++) {
            int slotIdx = CargoStationBlockEntity.UPGRADE_START + i;
            addSlot(createMachineSlot(
                    container,
                    slotIdx,
                    363,
                    102 + i * 18,
                    stack -> TreraNative.isSupportedUpgrade(stack)
                            && DroneLinks.canInstall(container, CargoStationBlockEntity.UPGRADE_START, slotIdx,
                                    stack, TreraNative.itemId(stack), true),
                    -1
            ));
        }

        // 66..101: Player Inventory & Hotbar
        addPlayerInventorySlots(playerInventory);
    }

    @Override
    protected int machineSlotCount() {
        return MACHINE_SLOTS;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (isRemoteMode()) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        int outboundEnd = CargoStationBlockEntity.OUTBOUND_START + CargoStationBlockEntity.OUTBOUND_SLOTS;
        if (index < MACHINE_SLOTS) {
            if (!moveItemStackTo(stack, MACHINE_SLOTS, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            String id = TreraNative.itemId(stack);
            if (TransiteraApi.rfChips().isRegisteredChipItem(id)) {
                if (!moveItemStackTo(stack, CargoStationBlockEntity.RF_CHIP_SLOT, CargoStationBlockEntity.RF_CHIP_SLOT + 1, false)
                        && !moveItemStackTo(stack, CargoStationBlockEntity.OUTBOUND_START, outboundEnd, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (isAirborneDroneItem(stack)) {
                int bayEnd = CargoStationBlockEntity.DRONE_BAY_START + CargoStationBlockEntity.DRONE_BAY_COUNT;
                if (!moveItemStackTo(stack, CargoStationBlockEntity.DRONE_BAY_START, bayEnd, false)
                        && !moveItemStackTo(stack, CargoStationBlockEntity.OUTBOUND_START, outboundEnd, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (TreraNative.isSingleUseBattery(stack)) {
                if (!moveItemStackTo(stack, CargoStationBlockEntity.BATTERY_SLOT, CargoStationBlockEntity.BATTERY_SLOT + 1, false)
                        && !moveItemStackTo(stack, CargoStationBlockEntity.OUTBOUND_START, outboundEnd, false)) {
                    return ItemStack.EMPTY;
                }
            } else if (TreraNative.isSupportedUpgrade(stack)) {
                if (!moveItemStackTo(stack, CargoStationBlockEntity.UPGRADE_START, MACHINE_SLOTS, false)
                        && (UpgradeSummary.isDroneUpgrade(id)
                            || !moveItemStackTo(stack, CargoStationBlockEntity.OUTBOUND_START, outboundEnd, false))) {
                    return ItemStack.EMPTY;
                }
            } else if (!moveItemStackTo(stack, CargoStationBlockEntity.OUTBOUND_START, outboundEnd, false)) {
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
