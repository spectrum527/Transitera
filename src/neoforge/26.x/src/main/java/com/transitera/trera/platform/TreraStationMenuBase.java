package com.transitera.trera.platform;

import com.machinera.mhera.gui.DeviceAccessMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * NeoForge 26.x container menu base bridging {@link ContainerInput} into a version-neutral click guard.
 */
public abstract class TreraStationMenuBase extends DeviceAccessMenu {

    protected TreraStationMenuBase(MenuType<?> menuType, int containerId, Inventory inventory, BlockEntity station) {
        super(menuType, containerId, inventory, station);
    }

    /** Returns {@code true} if this container click must be blocked (e.g. remote read-only mode). */
    protected boolean shouldBlockContainerClick(
            int slotId,
            int button,
            boolean isQuickMove,
            boolean isPickupAll,
            boolean isQuickCraft,
            Player player
    ) {
        return false;
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player player) {
        if (shouldBlockContainerClick(
                slotId,
                button,
                input == ContainerInput.QUICK_MOVE,
                input == ContainerInput.PICKUP_ALL,
                input == ContainerInput.QUICK_CRAFT,
                player
        )) {
            sendAllDataToRemote();
            return;
        }
        super.clicked(slotId, button, input, player);
    }
}
