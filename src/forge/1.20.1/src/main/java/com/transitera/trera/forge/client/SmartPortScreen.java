package com.transitera.trera.forge.client;

import com.transitera.trera.forge.block.SmartPortBlockEntity;
import com.transitera.trera.forge.gui.SmartPortMenu;
import com.transitera.trera.forge.network.S2CStationSyncPacket;
import com.transitera.trera.forge.util.TreraCoords;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/**
 * Forge 1.20.1 client screen for {@link SmartPortMenu} bound to the 512x256
 * {@code trera:textures/gui/smart_port.png} atlas, rendering the Middle Deck Harbor Telemetry LCD
 * at {@code (7, 56, 340, 18)}.
 */
public class SmartPortScreen extends AbstractStationScreen<SmartPortMenu> {

    private static final ResourceLocation TEXTURE = TreraCoords.id("textures/gui/smart_port.png");

    public SmartPortScreen(SmartPortMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, TEXTURE);
    }

    @Override
    protected void renderExtraLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        // Middle Deck Harbor Telemetry LCD at (7, 56, 340, 18) -> text at (12, 61), maxWidth = 330
        boolean boatDocked = this.sync != null && this.sync.vehicleReady();
        boolean hasBerth = this.sync != null && this.sync.hasWaterBerth();
        boolean waterOk = hasBerth && (this.sync.targetWaterConnected() || !this.sync.hasTarget());

        String berthText = Component.translatable(boatDocked ? "gui.trera.berth_docked" : "gui.trera.berth_empty").getString();
        String waterText = Component.translatable(waterOk ? "gui.trera.water_ok" : "gui.trera.water_blocked").getString();
        String separator = "  |  ";
        int totalW = this.font.width(berthText) + this.font.width(separator) + this.font.width(waterText);

        int berthColor = boatDocked ? colorGreen() : colorAmber();
        int waterColor = waterOk ? colorCyan() : colorRed();

        if (totalW <= 330) {
            int x = 12;
            guiGraphics.drawString(this.font, berthText, x, 61, berthColor, false);
            x += this.font.width(berthText);
            guiGraphics.drawString(this.font, separator, x, 61, colorMuted(), false);
            x += this.font.width(separator);
            guiGraphics.drawString(this.font, waterText, x, 61, waterColor, false);
        } else {
            drawFittedLcdText(guiGraphics, berthText + " | " + waterText, 12, 61, 330, boatDocked && waterOk ? colorCyan() : colorAmber());
        }
    }

    @Override
    protected String formatTargetReadout() {
        if (this.sync == null || !this.sync.hasTarget()) {
            return Component.translatable("gui.trera.no_target").getString();
        }
        S2CStationSyncPacket.TargetSummary summary = findSelectedTargetSummary();
        if (summary == null) {
            return "(" + this.sync.targetPos().getX() + "," + this.sync.targetPos().getY() + "," + this.sync.targetPos().getZ() + ")";
        }
        boolean waterOk = this.sync.hasWaterBerth() && this.sync.targetWaterConnected();
        String waterTag = waterOk ? "OK" : "?";
        return summary.displayName() + " [" + summary.manhattanDistance() + "m " + waterTag + "]";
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
        return (this.sync.hasWaterBerth() && this.sync.targetWaterConnected()) ? colorCyan() : colorAmber();
    }

    @Override
    protected boolean isStatusBadgeHealthy(S2CStationSyncPacket sync) {
        return sync.vehicleReady() && sync.hasWaterBerth();
    }

    @Override
    @Nullable
    protected Component emptySlotTooltip(int slotIndex) {
        if (slotIndex >= SmartPortBlockEntity.SLOT_OUTBOUND_START
                && slotIndex < SmartPortBlockEntity.SLOT_OUTBOUND_START + SmartPortBlockEntity.SLOT_OUTBOUND_COUNT) {
            return Component.translatable("gui.trera.slot.outbound");
        }
        if (slotIndex >= SmartPortBlockEntity.SLOT_STORAGE_START
                && slotIndex < SmartPortBlockEntity.SLOT_STORAGE_START + SmartPortBlockEntity.SLOT_STORAGE_COUNT) {
            return Component.translatable("gui.trera.slot.storage");
        }
        if (slotIndex == SmartPortBlockEntity.SLOT_BATTERY) {
            return Component.translatable("gui.trera.slot.battery");
        }
        if (slotIndex >= SmartPortBlockEntity.SLOT_UPGRADE_START
                && slotIndex < SmartPortBlockEntity.TOTAL_SLOTS) {
            return Component.translatable("gui.trera.slot.upgrade");
        }
        return null;
    }
}
