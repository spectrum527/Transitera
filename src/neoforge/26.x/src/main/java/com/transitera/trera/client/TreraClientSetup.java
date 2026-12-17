package com.transitera.trera.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.transitera.trera.TreraRegistries;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.network.TerminalActionPayload;
import com.transitera.trera.platform.TreraNative;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.object.boat.BoatModel;
import net.minecraft.client.renderer.entity.BoatRenderer;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/**
 * NeoForge 26.x client registration for screens, keybinds, model layers, entity renderers, and BERs.
 */
public final class TreraClientSetup {

    private static final KeyMapping.Category TRERA_KEY_CATEGORY = new KeyMapping.Category(
            Identifier.fromNamespaceAndPath(LogisticsConstants.MOD_ID, "main")
    );

    public static final KeyMapping OPEN_TERMINAL_KEY = new KeyMapping(
            "key.trera.open_terminal",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            TRERA_KEY_CATEGORY
    );

    // BoatRenderer maps layer "trera:boat/electric_cargo_boat" -> "trera:textures/entity/boat/electric_cargo_boat.png"
    private static final ModelLayerLocation ELECTRIC_CARGO_BOAT_LAYER = new ModelLayerLocation(
            Identifier.fromNamespaceAndPath(LogisticsConstants.MOD_ID, "boat/electric_cargo_boat"),
            "main"
    );

    private TreraClientSetup() {
    }

    /** Installs client-only mod and game event bus listeners on 26.x. */
    public static void install(IEventBus modBus) {
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> {
            event.registerCategory(TRERA_KEY_CATEGORY);
            event.register(OPEN_TERMINAL_KEY);
        });

        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> {
            Minecraft mc = Minecraft.getInstance();
            while (OPEN_TERMINAL_KEY.consumeClick()) {
                if (mc.player != null && TreraScreenAccess.currentScreen(mc) == null) {
                    TreraNative.sendToServer(TerminalActionPayload.openFromKeybind());
                }
            }
        });

        modBus.addListener(RegisterMenuScreensEvent.class, event -> {
            event.register(TreraRegistries.SMART_PORT_MENU.get(), SmartPortScreen::new);
            event.register(TreraRegistries.CARGO_STATION_MENU.get(), CargoStationScreen::new);
            event.register(TreraRegistries.ENERGY_STATION_MENU.get(), CargoStationScreen::new);
            event.register(TreraRegistries.ELECTRIC_CARGO_BOAT_MENU.get(), ContainerScreen::new);
        });

        modBus.addListener(EntityRenderersEvent.RegisterLayerDefinitions.class, event -> {
            // Bind 128x128 ChestBoatModel layer definition to electric_cargo_boat
            event.registerLayerDefinition(ELECTRIC_CARGO_BOAT_LAYER, BoatModel::createChestBoatModel);
            event.registerLayerDefinition(
                    CargoDroneModel.LAYER_LOCATION,
                    CargoDroneModelGeometry::createLayerDefinition
            );
        });

        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class, event -> {
            event.registerEntityRenderer(
                    TreraRegistries.ELECTRIC_CARGO_BOAT_ENTITY.get(),
                    context -> new BoatRenderer(context, ELECTRIC_CARGO_BOAT_LAYER)
            );
            event.registerEntityRenderer(
                    TreraRegistries.CARGO_DRONE_ENTITY.get(),
                    CargoDroneRenderer::new
            );
            event.registerBlockEntityRenderer(
                    TreraRegistries.CARGO_STATION_BE.get(),
                    CargoStationRenderer::new
            );
            event.registerBlockEntityRenderer(
                    TreraRegistries.ENERGY_STATION_BE.get(),
                    CargoStationRenderer::new
            );
        });
    }
}
