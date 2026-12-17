package com.transitera.trera.client;

import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.menu.CargoStationMenu;
import com.transitera.trera.network.StationSyncPayload;
import com.transitera.trera.world.DroneLinks;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Cargo Station interactive GUI screen bound to {@code assets/trera/textures/gui/cargo_station.png}.
 */
public final class CargoStationScreen extends AbstractLogisticsScreen<CargoStationMenu> {

    public CargoStationScreen(CargoStationMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
    }

    @Override
    protected String guiTextureName() {
        return menu.energyStation() ? "energy_station" : "cargo_station";
    }

    @Override
    protected String formatTargetReadout(StationSyncPayload state) {
        if (!state.hasTarget()) {
            return Component.translatable("gui.trera.no_target").getString();
        }
        StationSyncPayload.TargetInfo info = state.selectedTargetInfo();
        if (info == null) {
            return DroneLinks.dimensionLabel(state.targetDimension()) + "(" + state.targetPos().getX() + "," + state.targetPos().getY() + "," + state.targetPos().getZ() + ")";
        }
        String suffix = (info.dimension().isEmpty() ? " " + info.distance() + "m " : " ")
                + info.freeBays() + "/" + LogisticsConstants.CARGO_STATION_DRONE_BAYS;
        return fitTargetReadout(DroneLinks.dimensionLabel(info.dimension()) + info.displayName(), suffix, TARGET_LCD_TEXT_WIDTH);
    }

    private String rangeKey(StationSyncPayload.TargetInfo info) {
        if (!info.dimension().isEmpty()) {
            return info.reachableFlag() ? "gui.trera.rift" : "gui.trera.rf_none";
        }
        return info.reachableFlag() ? "gui.trera.in_range" : "gui.trera.out_of_range";
    }

    @Override
    protected void paintExtraPanel(ScreenCanvas canvas, StationSyncPayload state) {
        if (menu.energyStation()) {
            canvas.drawString(Component.translatable("gui.trera.batteries_full"), 8, 153, COLOR_LABEL);
            canvas.drawClippedString(menu.batteryProgress(true), 15, 169, 72, COLOR_LCD_AMBER);
            canvas.drawString(Component.translatable("gui.trera.batteries_empty"), 8, 187, COLOR_LABEL);
            canvas.drawClippedString(menu.batteryProgress(false), 15, 203, 72, COLOR_LCD_CYAN);
        }

        // 1. RF Range Mini-LCD at (26, 56, 42, 18) -> centered inside inner (27..66) at y = 61
        int range = state.rfRange();
        String rfText;
        if (range == RfChipSpec.UNLIMITED_RANGE) {
            rfText = Component.translatable("gui.trera.rf_range", "∞").getString();
        } else if (range > 0) {
            rfText = Component.translatable("gui.trera.rf_range", range).getString();
        } else {
            rfText = Component.translatable("gui.trera.rf_none").getString();
        }
        int rfColor = range > 0 ? COLOR_LCD_CYAN : COLOR_LCD_AMBER;
        int rfWidth = Math.min(38, font.width(rfText));
        int rfX = 27 + Math.max(0, (40 - rfWidth) / 2);
        canvas.drawClippedString(rfText, rfX, 61, 38, rfColor);

        // 2. Flight Deck Status LCD at (186, 56, 161, 18) -> render at (189, 61), maxWidth = 156
        String baysText = Component.translatable("gui.trera.flight_deck_ready", state.readyVehicleCount()).getString();
        int baysColor = state.readyVehicleCount() > 0 ? COLOR_LCD_CYAN : COLOR_LCD_AMBER;

        StationSyncPayload.TargetInfo info = state.selectedTargetInfo();
        if (info == null) {
            canvas.drawClippedString(baysText, 189, 61, 156, baysColor);
            return;
        }

        String rangeText = Component.translatable(rangeKey(info)).getString();
        int baysW = font.width(baysText);
        int rangeW = font.width(rangeText);
        String sep = (baysW + font.width(" | ") + rangeW <= 156) ? " | " : " ";
        int sepW = font.width(sep);

        canvas.drawClippedString(baysText, 189, 61, Math.min(92, baysW + 1), baysColor);
        int afterBays = 189 + Math.min(92, baysW);
        canvas.drawClippedString(sep, afterBays, 61, sepW + 1, COLOR_LCD_MUTED);
        int remain = Math.max(20, 156 - (afterBays + sepW - 189));
        canvas.drawClippedString(
                rangeText,
                afterBays + sepW,
                61,
                remain,
                info.reachableFlag() ? COLOR_LCD_GREEN : COLOR_LCD_RED
        );
    }

    @Override
    protected List<Component> buildTargetTooltip(StationSyncPayload.TargetInfo info) {
        return List.of(
                Component.literal(info.displayName()
                        + " (" + info.pos().getX() + ", " + info.pos().getY() + ", " + info.pos().getZ() + ")"),
                info.dimension().isEmpty() ? Component.translatable("gui.trera.distance", info.distance())
                        : Component.translatable("gui.trera.rift_destination", info.dimension()),
                Component.translatable("gui.trera.bays", info.freeBays(), LogisticsConstants.CARGO_STATION_DRONE_BAYS),
                Component.translatable(rangeKey(info))
        );
    }

    @Override
    protected List<Component> buildVehicleBadgeTooltip(StationSyncPayload state) {
        return List.of(Component.translatable("gui.trera.flight_deck_ready", state.readyVehicleCount()));
    }
}
