package com.transitera.trera.qa;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;

/**
 * Forge 1.19.2 QA compatibility shim for recipe outputs and client atlas/connect APIs.
 */
final class QaForgeCompat {

    private QaForgeCompat() {
    }

    static ItemStack recipeResult(Recipe<?> recipe, MinecraftServer server) {
        return recipe.getResultItem();
    }

    static ResourceLocation spriteName(TextureAtlasSprite sprite) {
        return sprite.getName();
    }

    static void startConnecting(Screen parent, Minecraft mc, ServerAddress addr, ServerData data) {
        ConnectScreen.startConnecting(parent, mc, addr, data);
    }
}
