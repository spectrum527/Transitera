package com.transitera.trera.forge.client;

import com.transitera.trera.forge.block.CargoStationBlockEntity;
import com.transitera.trera.forge.gui.CargoStationMenu;
import com.transitera.trera.forge.network.S2CStationSyncPacket;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.world.DroneLinks;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/**
 * Forge 1.20.1 client screen for {@link CargoStationMenu} bound to the 512x256
 * {@code trera:textures/gui/cargo_station.png} atlas, rendering the RF Range mini-LCD at
 * {@code (26, 56, 42, 18)} and Flight Deck Status LCD at {@code (186, 56, 161, 18)}.
 */
public class CargoStationScreen extends AbstractStationScreen<CargoStationMenu> {

    private static final ResourceLocation TEXTURE = TreraCoords.id("textures/gui/cargo_station.png");

    public CargoStationScreen(CargoStationMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, menu.energyStation()
                ? TreraCoords.id("textures/gui/energy_station.png") : TEXTURE);
    }

    @Override
    protected void renderExtraLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (menu.energyStation()) {
            guiGraphics.drawString(this.font, Component.translatable("gui.trera.batteries_full"), 8, 153, 0x2C3440, false);
            drawFittedLcdText(guiGraphics, menu.batteryProgress(true), 15, 169, 72, colorAmber());
            guiGraphics.drawString(this.font, Component.translatable("gui.trera.batteries_empty"), 8, 187, 0x2C3440, false);
            drawFittedLcdText(guiGraphics, menu.batteryProgress(false), 15, 203, 72, colorCyan());
        }
        // RF Range Mini-LCD box at (26, 56, 42, 18) -> centered around (29, 61)
        int range = this.sync == null ? 0 : this.sync.rfRange();
        String rangeText = range > 0
                ? Component.translatable("gui.trera.rf_range", range == Integer.MAX_VALUE ? "∞" : Integer.toString(range)).getString()
                : Component.translatable("gui.trera.rf_none").getString();
        int rangeColor = range > 0 ? colorCyan() : colorRed();
        int rawRangeW = this.font.width(rangeText);
        if (rawRangeW <= 38) {
            int rx = 26 + (42 - rawRangeW) / 2;
            guiGraphics.drawString(this.font, rangeText, rx, 61, rangeColor, false);
        } else {
            drawFittedLcdText(guiGraphics, rangeText, 28, 61, 38, rangeColor);
        }

        // Flight Deck Status LCD at (186, 56, 161, 18) -> text at (190, 61), maxWidth = 153
        int readyBays = countReadyDroneBays();
        String baysText = Component.translatable("gui.trera.flight_deck_ready", readyBays).getString();
        int baysColor = readyBays > 0 ? colorGreen() : colorAmber();

        String rfStatusText = null;
        int rfStatusColor = colorMuted();
        if (range <= 0) {
            rfStatusText = Component.translatable("gui.trera.rf_none").getString();
            rfStatusColor = colorRed();
        } else if (this.sync != null && this.sync.hasTarget()) {
            S2CStationSyncPacket.TargetSummary summary = findSelectedTargetSummary();
            int dist = summary != null
                    ? summary.manhattanDistance()
                    : this.menu.getStationPos().distManhattan(this.sync.targetPos());
            boolean inRange = this.sync.targetDimension().isEmpty() ? dist <= range : summary != null;
            String status = this.sync.targetDimension().isEmpty()
                    ? (inRange ? "gui.trera.in_range" : "gui.trera.out_of_range")
                    : (inRange ? "gui.trera.rift" : "status.trera.failure.target_not_found");
            rfStatusText = Component.translatable(status).getString();
            rfStatusColor = inRange ? colorCyan() : colorRed();
        }

        if (rfStatusText == null) {
            drawFittedLcdText(guiGraphics, baysText, 190, 61, 153, baysColor);
        } else {
            String sep = " | ";
            int combinedW = this.font.width(baysText) + this.font.width(sep) + this.font.width(rfStatusText);
            if (combinedW <= 153) {
                int x = 190;
                guiGraphics.drawString(this.font, baysText, x, 61, baysColor, false);
                x += this.font.width(baysText);
                guiGraphics.drawString(this.font, sep, x, 61, colorMuted(), false);
                x += this.font.width(sep);
                guiGraphics.drawString(this.font, rfStatusText, x, 61, rfStatusColor, false);
            } else {
                int mergedColor = rfStatusColor == colorRed() ? colorRed() : (readyBays > 0 ? colorCyan() : colorAmber());
                drawFittedLcdText(guiGraphics, baysText + sep + rfStatusText, 190, 61, 153, mergedColor);
            }
        }
    }

    private int countReadyDroneBays() {
        int count = 0;
        for (int bay = 0; bay < CargoStationBlockEntity.DRONE_BAY_COUNT; bay++) {
            int idx = menu.layout.bays + bay;
            if (idx < this.menu.slots.size() && this.menu.getSlot(idx).hasItem()) {
                count++;
            }
        }
        return count;
    }

    @Override
    protected String formatTargetReadout() {
        if (this.sync == null || !this.sync.hasTarget()) {
            return Component.translatable("gui.trera.no_target").getString();
        }
        S2CStationSyncPacket.TargetSummary summary = findSelectedTargetSummary();
        String dimension = this.sync.targetDimension();
        String prefix = DroneLinks.dimensionLabel(dimension);
        if (summary == null) {
            return prefix + "(" + this.sync.targetPos().getX() + "," + this.sync.targetPos().getY() + "," + this.sync.targetPos().getZ() + ")";
        }
        return prefix + summary.displayName()
                + (dimension.isEmpty() ? " " + summary.manhattanDistance() + "m" : "")
                + " [" + summary.freeBays() + "/" + summary.maxBays() + "]";
    }

    @Override
    protected int targetReadoutColor() {
        if (this.sync == null || !this.sync.hasTarget()) {
            return colorMuted();
        }
        S2CStationSyncPacket.TargetSummary summary = findSelectedTargetSummary();
        if (summary == null) {
            return colorAmber();
        }
        int range = this.sync.rfRange();
        if (range <= 0 || summary.manhattanDistance() > range) {
            return colorRed();
        }
        if (summary.freeBays() <= 0) {
            return colorAmber();
        }
        return colorCyan();
    }

    @Override
    protected boolean isStatusBadgeHealthy(S2CStationSyncPacket sync) {
        return sync.vehicleReady() && sync.rfRange() > 0;
    }

    @Override
    @Nullable
    protected Component emptySlotTooltip(int slotIndex) {
        if (slotIndex >= CargoStationBlockEntity.SLOT_OUTBOUND_START
                && slotIndex < menu.layout.zoneSize) {
            return Component.translatable(menu.energyStation() ? "gui.trera.slot.charge" : "gui.trera.slot.outbound");
        }
        if (slotIndex >= menu.layout.zoneSize
                && slotIndex < menu.layout.chip) {
            return Component.translatable(menu.energyStation() ? "gui.trera.slot.discharge" : "gui.trera.slot.storage");
        }
        if (slotIndex == menu.layout.chip) {
            return Component.translatable("gui.trera.slot.rf_chip");
        }
        if (slotIndex >= menu.layout.bays
                && slotIndex < menu.layout.bays + CargoStationBlockEntity.DRONE_BAY_COUNT) {
            return Component.translatable("gui.trera.slot.drone_bay");
        }
        if (slotIndex == menu.layout.fuel) {
            return Component.translatable("gui.trera.slot.battery");
        }
        if (slotIndex >= menu.layout.upgrades
                && slotIndex < menu.layout.machineSlots) {
            return Component.translatable("gui.trera.slot.upgrade");
        }
        return null;
    }
}
