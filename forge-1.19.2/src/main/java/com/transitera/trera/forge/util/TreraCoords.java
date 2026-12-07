package com.transitera.trera.forge.util;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.Vec3d;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Conversion utilities and common/mod tag helpers between Minecraft Forge 1.19.2 types and
 * pure-Java {@code trera.core} types.
 */
public final class TreraCoords {

    /** Common Forge wrench item tag ({@code #forge:tools/wrench}). */
    public static final TagKey<Item> TAG_FORGE_TOOLS_WRENCH = itemTag("forge", "tools/wrench");

    /** Plural fallback wrench item tag ({@code #forge:tools/wrenches}). */
    public static final TagKey<Item> TAG_FORGE_TOOLS_WRENCHES = itemTag("forge", "tools/wrenches");

    /** Legacy/alias common wrench item tag ({@code #forge:wrenches}). */
    public static final TagKey<Item> TAG_FORGE_WRENCHES = itemTag("forge", "wrenches");

    /** Optional Transitera item tag extending the single-use battery slot ({@code #trera:single_use_batteries}). */
    public static final TagKey<Item> TAG_SINGLE_USE_BATTERIES =
            itemTag(LogisticsConstants.MOD_ID, "single_use_batteries");

    /** Common Forge relocation-protection block tag ({@code #forge:relocation_not_supported}). */
    public static final TagKey<Block> TAG_FORGE_RELOCATION_NOT_SUPPORTED =
            blockTag("forge", "relocation_not_supported");

    private static final Map<String, TagKey<Item>> ITEM_TAG_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, TagKey<Fluid>> FLUID_TAG_CACHE = new ConcurrentHashMap<>();

    private TreraCoords() {
    }

    /** Creates an item {@link TagKey} for the given namespace and path. */
    public static TagKey<Item> itemTag(String namespace, String path) {
        return TagKey.create(Registry.ITEM_REGISTRY, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    /** Creates a block {@link TagKey} for the given namespace and path. */
    public static TagKey<Block> blockTag(String namespace, String path) {
        return TagKey.create(Registry.BLOCK_REGISTRY, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    /** Creates a fluid {@link TagKey} for the given namespace and path. */
    public static TagKey<Fluid> fluidTag(String namespace, String path) {
        return TagKey.create(Registry.FLUID_REGISTRY, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    /** Returns {@code true} if {@code stack} matches the qualified item tag ID (without leading {@code '#'}). */
    public static boolean matchesItemTag(ItemStack stack, String rawTagId) {
        if (stack == null || stack.isEmpty() || rawTagId == null || rawTagId.isBlank()) {
            return false;
        }
        String clean = rawTagId.startsWith("#") ? rawTagId.substring(1) : rawTagId;
        TagKey<Item> key = ITEM_TAG_CACHE.computeIfAbsent(clean, id -> {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            return rl == null ? null : TagKey.create(Registry.ITEM_REGISTRY, rl);
        });
        return key != null && stack.is(key);
    }

    /** Returns {@code true} if {@code fluidState} matches the qualified fluid tag ID (without leading {@code '#'}). */
    public static boolean matchesFluidTag(FluidState fluidState, String rawTagId) {
        if (fluidState == null || fluidState.isEmpty() || rawTagId == null || rawTagId.isBlank()) {
            return false;
        }
        String clean = rawTagId.startsWith("#") ? rawTagId.substring(1) : rawTagId;
        TagKey<Fluid> key = FLUID_TAG_CACHE.computeIfAbsent(clean, id -> {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            return rl == null ? null : TagKey.create(Registry.FLUID_REGISTRY, rl);
        });
        return key != null && fluidState.is(key);
    }

    /**
     * Returns the single-use battery credit value of one item in {@code stack}, consulting
     * {@link com.transitera.trera.api.catalog.BatteryFuelRegistry} and {@code #trera:single_use_batteries}.
     */
    public static int batteryFuelCredit(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        int registered = TransiteraApi.batteryFuels().batteryEquivalentOf(
                itemId(stack),
                (item, tagId) -> matchesItemTag(stack, tagId)
        );
        if (registered > 0) {
            return registered;
        }
        if (stack.is(TAG_SINGLE_USE_BATTERIES)) {
            return 1;
        }
        return 0;
    }

    /** Returns {@code true} if {@code stack} is a supported single-use battery fuel item. */
    public static boolean isSingleUseBattery(ItemStack stack) {
        return batteryFuelCredit(stack) > 0;
    }

    /**
     * Returns {@code true} if {@code stack} is a third-party wrench ({@code #forge:tools/wrench},
     * {@code #forge:tools/wrenches}, or {@code #forge:wrenches}), excluding Machinera's own wrench items
     * so Machinera's {@code WrenchTarget} never double-triggers.
     */
    public static boolean isThirdPartyWrench(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        String id = itemId(stack);
        if (id.startsWith(LogisticsConstants.MHERA_MOD_ID + ":")) {
            return false;
        }
        return stack.is(TAG_FORGE_TOOLS_WRENCH)
                || stack.is(TAG_FORGE_TOOLS_WRENCHES)
                || stack.is(TAG_FORGE_WRENCHES);
    }

    /** Creates a {@link ResourceLocation} in the {@code trera} namespace. */
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(LogisticsConstants.MOD_ID, path);
    }

    /** Converts a Minecraft {@link BlockPos} to a {@link BlockPos3i}. */
    public static BlockPos3i toCore(BlockPos pos) {
        return new BlockPos3i(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Converts a {@link BlockPos3i} to a Minecraft {@link BlockPos}. */
    public static BlockPos toMc(BlockPos3i pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    /** Converts a Minecraft {@link Vec3} to a {@link Vec3d}. */
    public static Vec3d toCore(Vec3 vec) {
        return new Vec3d(vec.x, vec.y, vec.z);
    }

    /** Converts a {@link Vec3d} to a Minecraft {@link Vec3}. */
    public static Vec3 toMc(Vec3d vec) {
        return new Vec3(vec.x(), vec.y(), vec.z());
    }

    /** Returns the canonical qualified item registry ID for {@code stack}, or {@code ""} if empty/unregistered. */
    public static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        return itemId(stack.getItem());
    }

    /** Returns the canonical qualified item registry ID for {@code item}, or {@code ""} if unregistered. */
    public static String itemId(Item item) {
        if (item == null) {
            return "";
        }
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
        return key == null ? "" : key.toString();
    }

    /** Returns the canonical qualified block registry ID for {@code block}, or {@code ""} if unregistered. */
    public static String blockId(Block block) {
        if (block == null) {
            return "";
        }
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(block);
        return key == null ? "" : key.toString();
    }

    /** Returns the canonical qualified fluid registry ID for {@code fluid}, or {@code ""} if unregistered. */
    public static String fluidId(Fluid fluid) {
        if (fluid == null) {
            return "";
        }
        ResourceLocation key = ForgeRegistries.FLUIDS.getKey(fluid);
        return key == null ? "" : key.toString();
    }
}
