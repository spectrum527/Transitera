package com.transitera.trera.qa;

import com.google.gson.JsonObject;
import com.machinera.mhera.gui.DeviceAccessMenu;
import com.transitera.trera.client.AbstractLogisticsScreen;
import com.transitera.trera.network.StationSyncPayload;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

/**
 * QA-only screen probe strictly inside {@code com.transitera.trera.qa} (zero split-package conflict!)
 * operating {@link AbstractLogisticsScreen} widgets via public {@link Screen#children()}.
 */
public final class TreraScreenProbe {

    private TreraScreenProbe() {
    }

    private static List<EditBox> editBoxes(Screen screen) {
        return screen.children().stream()
                .filter(EditBox.class::isInstance)
                .map(EditBox.class::cast)
                .toList();
    }

    private static List<Button> buttons(Screen screen) {
        return screen.children().stream()
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .toList();
    }

    public static void recordScreenState(Screen screen, JsonObject out) {
        if (!(screen instanceof AbstractLogisticsScreen<?> ls)) {
            return;
        }
        List<EditBox> edits = editBoxes(screen);
        List<Button> btns = buttons(screen);
        if (ls.getMenu().showsAccessPanel()) {
            out.addProperty("energyStation", ls.getMenu().energyStation());
            out.addProperty("accessChannel", ls.getMenu().accessChannel());
            out.addProperty("accessTop", DeviceAccessMenu.accessMode(ls.getMenu().accessData(), 0));
            out.addProperty("menuSlots", ls.getMenu().slots.size());
            btns = btns.subList(1, btns.size());
        }
        if (edits.size() >= 4) {
            out.addProperty("nameBoxText", edits.get(0).getValue());
            out.addProperty("xBoxText", edits.get(1).getValue());
            out.addProperty("yBoxText", edits.get(2).getValue());
            out.addProperty("zBoxText", edits.get(3).getValue());
        }
        if (btns.size() >= 8) {
            out.addProperty("autoReturnBtnText", btns.get(4).getMessage().getString());
            out.addProperty("priorityBtnText", btns.get(5).getMessage().getString());
            out.addProperty("swapBtnPresent", true);
        }
        StationSyncPayload sync = ls.getMenu().syncedState();
        if (sync != null) {
            out.addProperty("syncPresent", true);
            out.addProperty("syncStationName", sync.stationName());
            out.addProperty("syncStoredEu", sync.storedFe());
            out.addProperty("syncMaxEu", sync.maxFe());
            out.addProperty("syncIoUpgrades", sync.ioUpgrades());
            out.addProperty("syncIoFePerTick", sync.inputFePerTick());
            out.addProperty("syncAutoReturn", sync.autoReturn());
            out.addProperty("syncPriority", sync.energyPriority().name());
            out.addProperty("syncHasTarget", sync.hasTarget());
            out.addProperty("syncTargetPos",
                    sync.targetPos().getX() + "," + sync.targetPos().getY() + "," + sync.targetPos().getZ());
            out.addProperty("syncStatusKey", sync.statusKey());
            out.addProperty("syncChunkLoader", sync.chunkLoaderActive());
            out.addProperty("syncVehicleReady", sync.vehicleReady());
            out.addProperty("syncReadyVehicleCount", sync.readyVehicleCount());
            out.addProperty("syncRfRange", sync.rfRange());
            out.addProperty("syncTargetCount", sync.targets().size());
        } else {
            out.addProperty("syncPresent", false);
        }
    }

    public static void renameAndSave(Screen screen, String newName) {
        if (!(screen instanceof AbstractLogisticsScreen<?>)) {
            throw new IllegalStateException("Not an AbstractLogisticsScreen: " + screen);
        }
        List<EditBox> edits = editBoxes(screen);
        List<Button> btns = buttons(screen);
        edits.get(0).setValue(newName);
        QaClientPlatform.pressButton(btns.get(((AbstractLogisticsScreen<?>) screen).getMenu().showsAccessPanel() ? 1 : 0));
    }

    public static void clickButton(Screen screen, String which) {
        if (!(screen instanceof AbstractLogisticsScreen<?>)) {
            throw new IllegalStateException("Not an AbstractLogisticsScreen: " + screen);
        }
        List<Button> btns = buttons(screen);
        var menu = ((AbstractLogisticsScreen<?>) screen).getMenu();
        if (menu.showsAccessPanel()) {
            if (which.equals("access")) {
                QaClientPlatform.pressButton(btns.get(0));
                return;
            }
            if (which.equals("energy") || which.equals("top_input")) {
                int button = which.equals("energy") ? DeviceAccessMenu.channelButton(2)
                        : DeviceAccessMenu.accessButton(0, 3);
                Minecraft.getInstance().gameMode.handleInventoryButtonClick(menu.containerId, button);
                return;
            }
            btns = btns.subList(1, btns.size());
        }
        int idx = switch (which) {
            case "save" -> 0;
            case "prev_target" -> 1;
            case "next_target" -> 2;
            case "apply_coords" -> 3;
            case "toggle_autoreturn" -> 4;
            case "toggle_priority" -> 5;
            case "dispatch" -> 6;
            case "swap" -> 7;
            default -> throw new IllegalArgumentException("Unknown GUI button: " + which);
        };
        QaClientPlatform.pressButton(btns.get(idx));
    }

    public static void setCoordsAndApply(Screen screen, int x, int y, int z) {
        if (!(screen instanceof AbstractLogisticsScreen<?>)) {
            throw new IllegalStateException("Not an AbstractLogisticsScreen: " + screen);
        }
        List<EditBox> edits = editBoxes(screen);
        List<Button> btns = buttons(screen);
        edits.get(1).setValue(Integer.toString(x));
        edits.get(2).setValue(Integer.toString(y));
        edits.get(3).setValue(Integer.toString(z));
        QaClientPlatform.pressButton(btns.get(((AbstractLogisticsScreen<?>) screen).getMenu().showsAccessPanel() ? 4 : 3));
    }
}
