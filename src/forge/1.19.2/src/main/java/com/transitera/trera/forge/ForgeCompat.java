package com.transitera.trera.forge;

import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.item.OperationTerminalItem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Material;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Forge 1.19.2 compatibility shim isolating Minecraft 1.19.2 vs 1.20.1 API differences so
 * {@code src/forge/shared} compiles cleanly against both targets.
 */
public final class ForgeCompat {

    /** Creative mode tab for Forge 1.19.2. */
    public static final CreativeModeTab CREATIVE_TAB = new CreativeModeTab(LogisticsConstants.MOD_ID) {
        @Override
        public ItemStack makeIcon() {
            return new ItemStack(TreraRegistries.SMART_PORT_ITEM.get());
        }

        @Override
        public void fillItemList(NonNullList<ItemStack> items) {
            items.add(new ItemStack(TreraRegistries.SMART_PORT_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.CARGO_STATION_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.ENERGY_STATION_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.COMM_BASE_STATION_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get()));
            items.add(OperationTerminalItem.createChargedStack());
            items.add(new ItemStack(TreraRegistries.ELECTRIC_CARGO_BOAT_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.TRANSPORT_DRONE_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.HEAVY_TRANSPORT_DRONE_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.RF_CHIP_1_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.RF_CHIP_2_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.RF_CHIP_3_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.CHUNK_LOADING_UPGRADE_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.DIMENSION_RIFT_UPGRADE_ITEM.get()));
            items.add(new ItemStack(TreraRegistries.SIGNAL_AMPLIFIER_UPGRADE_ITEM.get()));
        }
    };

    private ForgeCompat() {
    }

    /** Returns the Minecraft version label for logging. */
    public static String mcVersion() {
        return "1.19.2";
    }

    /** Returns the {@link Level} containing {@code entity}. */
    public static Level level(Entity entity) {
        return entity.level;
    }

    /** Returns the {@link ServerLevel} for {@code player}. */
    public static ServerLevel serverLevel(ServerPlayer player) {
        return player.getLevel();
    }

    /** Builds standard metallic machine block properties for Forge 1.19.2. */
    public static BlockBehaviour.Properties metalBlockProperties(
            float destroyTime,
            float explosionResistance,
            boolean noOcclusion
    ) {
        BlockBehaviour.Properties props = BlockBehaviour.Properties.of(Material.METAL)
                .strength(destroyTime, explosionResistance)
                .sound(SoundType.METAL)
                .requiresCorrectToolForDrops();
        return noOcclusion ? props.noOcclusion() : props;
    }

    /** Constructs a {@link ResourceLocation} from {@code namespace} and {@code path}. */
    public static ResourceLocation rl(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    /** Creates an item {@link TagKey}. */
    public static TagKey<Item> itemTag(ResourceLocation id) {
        return TagKey.create(Registry.ITEM_REGISTRY, id);
    }

    /** Creates a block {@link TagKey}. */
    public static TagKey<Block> blockTag(ResourceLocation id) {
        return TagKey.create(Registry.BLOCK_REGISTRY, id);
    }

    /** Creates a fluid {@link TagKey}. */
    public static TagKey<Fluid> fluidTag(ResourceLocation id) {
        return TagKey.create(Registry.FLUID_REGISTRY, id);
    }

    /** Returns {@code true} if {@code chunk} is at least in ticking status. */
    public static boolean isChunkTicking(LevelChunk chunk) {
        return chunk.getFullStatus().isOrAfter(ChunkHolder.FullChunkStatus.TICKING);
    }

    /** Returns {@code true} if both stacks have the same item type. */
    public static boolean isSameItem(ItemStack a, ItemStack b) {
        return ItemStack.isSame(a, b);
    }

    /** Sends a command success feedback line. */
    public static void sendCommandSuccess(CommandSourceStack source, Component message, boolean allowLogging) {
        source.sendSuccess(message, allowLogging);
    }

    /** Returns base {@link Item.Properties} attached to the Transitera creative tab on 1.19.2. */
    public static Item.Properties itemProperties() {
        return new Item.Properties().tab(CREATIVE_TAB);
    }

    /** Creates the Operation Terminal item, preserving 1.19.2 Search tab charged-variant listing. */
    public static OperationTerminalItem createOperationTerminalItem(Item.Properties properties) {
        return new OperationTerminalItem(properties) {
            @Override
            public void fillItemCategory(CreativeModeTab category, NonNullList<ItemStack> items) {
                if (allowedIn(category)) {
                    items.add(new ItemStack(this));
                    items.add(createChargedStack());
                }
            }
        };
    }

    /** Registers version-specific creative tab entries (no-op on 1.19.2 where tabs are static). */
    public static void registerCreativeTab(IEventBus modBus) {
        // CreativeModeTab is statically registered on 1.19.2.
    }
}
