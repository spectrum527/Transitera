package com.transitera.trera.platform;

import com.machinera.mhera.gui.DeviceAccessMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * NeoForge 1.21.1 container menu base bridging {@link ClickType} into a version-neutral click guard.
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
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (shouldBlockContainerClick(
                slotId,
                button,
                clickType == ClickType.QUICK_MOVE,
                clickType == ClickType.PICKUP_ALL,
                clickType == ClickType.QUICK_CRAFT,
                player
        )) {
            sendAllDataToRemote();
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }
}
