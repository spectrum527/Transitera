package com.transitera.trera.world;

import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.platform.TreraNbt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

final class DroneCodec {
    private DroneCodec() {}

    static CompoundTag tag(String data) {
        try {
            return TreraNbt.parseDroneTag(data);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException invalid) {
            throw new IllegalArgumentException("Invalid drone payload", invalid);
        }
    }

    static String encode(ServerLevel level, ItemStack stack) {
        return ItemStack.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE, level.registryAccess()), stack)
                .getOrThrow().toString();
    }

    static ItemStack decode(ServerLevel level, String payload) {
        return ItemStack.CODEC.parse(RegistryOps.create(NbtOps.INSTANCE, level.registryAccess()), tag(payload))
                .result().orElse(ItemStack.EMPTY);
    }

    static ItemStack legacy(String item) {
        return TreraNative.stack(item, 1);
    }

    static boolean same(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameComponents(first, second);
    }
}
