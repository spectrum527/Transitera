package com.transitera.trera.world;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

final class DroneCodec {
    private DroneCodec() {}

    static CompoundTag tag(String data) {
        try {
            return net.minecraft.nbt.TagParser.parseTag(data);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException invalid) {
            throw new IllegalArgumentException("Invalid drone payload", invalid);
        }
    }

    static String encode(ServerLevel level, ItemStack stack) {
        return stack.save(new CompoundTag()).toString();
    }

    static ItemStack decode(ServerLevel level, String payload) {
        return ItemStack.of(tag(payload));
    }

    static ItemStack legacy(String item) {
        var id = net.minecraft.resources.ResourceLocation.tryParse(item);
        var resolved = id == null ? null : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id);
        return resolved == null ? ItemStack.EMPTY : new ItemStack(resolved);
    }

    static boolean same(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameTags(first, second) && first.areCapsCompatible(second);
    }
}
