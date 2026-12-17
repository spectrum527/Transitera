package com.transitera.trera.forge;

import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.item.OperationTerminalItem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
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
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * Forge 1.20.1 compatibility shim isolating Minecraft 1.20.1 API differences so
 * {@code src/forge/shared} compiles cleanly against both 1.19.2 and 1.20.1.
 */
public final class ForgeCompat {

    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, LogisticsConstants.MOD_ID);

    public static final RegistryObject<CreativeModeTab> MAIN_TAB = CREATIVE_TABS.register(
            "main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.trera.main"))
                    .icon(() -> new ItemStack(TreraRegistries.SMART_PORT_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(TreraRegistries.SMART_PORT_ITEM.get());
                        output.accept(TreraRegistries.CARGO_STATION_ITEM.get());
                        output.accept(TreraRegistries.ENERGY_STATION_ITEM.get());
                        output.accept(TreraRegistries.COMM_BASE_STATION_ITEM.get());
                        output.accept(TreraRegistries.OPERATION_TERMINAL_ITEM.get());
                        output.accept(OperationTerminalItem.createChargedStack());
                        output.accept(TreraRegistries.ELECTRIC_CARGO_BOAT_ITEM.get());
                        output.accept(TreraRegistries.TRANSPORT_DRONE_ITEM.get());
                        output.accept(TreraRegistries.HEAVY_TRANSPORT_DRONE_ITEM.get());
                        output.accept(TreraRegistries.RF_CHIP_1_ITEM.get());
                        output.accept(TreraRegistries.RF_CHIP_2_ITEM.get());
                        output.accept(TreraRegistries.RF_CHIP_3_ITEM.get());
                        output.accept(TreraRegistries.CHUNK_LOADING_UPGRADE_ITEM.get());
                        output.accept(TreraRegistries.DIMENSION_RIFT_UPGRADE_ITEM.get());
                        output.accept(TreraRegistries.SIGNAL_AMPLIFIER_UPGRADE_ITEM.get());
                    })
                    .build()
    );

    private ForgeCompat() {
    }

    /** Returns the Minecraft version label for logging. */
    public static String mcVersion() {
        return "1.20.1";
    }

    /** Returns the {@link Level} containing {@code entity}. */
    public static Level level(Entity entity) {
        return entity.level();
    }

    /** Returns the {@link ServerLevel} for {@code player}. */
    public static ServerLevel serverLevel(ServerPlayer player) {
        return player.serverLevel();
    }

    /** Builds standard metallic machine block properties for Forge 1.20.1. */
    public static BlockBehaviour.Properties metalBlockProperties(
            float destroyTime,
            float explosionResistance,
            boolean noOcclusion
    ) {
        BlockBehaviour.Properties props = BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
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
        return TagKey.create(Registries.ITEM, id);
    }

    /** Creates a block {@link TagKey}. */
    public static TagKey<Block> blockTag(ResourceLocation id) {
        return TagKey.create(Registries.BLOCK, id);
    }

    /** Creates a fluid {@link TagKey}. */
    public static TagKey<Fluid> fluidTag(ResourceLocation id) {
        return TagKey.create(Registries.FLUID, id);
    }

    /** Returns {@code true} if {@code chunk} is at least in ticking status. */
    public static boolean isChunkTicking(LevelChunk chunk) {
        return chunk.getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING);
    }

    /** Returns {@code true} if both stacks have the same item type. */
    public static boolean isSameItem(ItemStack a, ItemStack b) {
        return ItemStack.isSameItem(a, b);
    }

    /** Sends a command success feedback line. */
    public static void sendCommandSuccess(CommandSourceStack source, Component message, boolean allowLogging) {
        source.sendSuccess(() -> message, allowLogging);
    }

    /** Returns base {@link Item.Properties} for 1.20.1 (tab contents are registered via {@link #MAIN_TAB}). */
    public static Item.Properties itemProperties() {
        return new Item.Properties();
    }

    /** Creates the Operation Terminal item on 1.20.1. */
    public static OperationTerminalItem createOperationTerminalItem(Item.Properties properties) {
        return new OperationTerminalItem(properties);
    }

    /** Registers the {@link DeferredRegister} for {@link CreativeModeTab} on 1.20.1. */
    public static void registerCreativeTab(IEventBus modBus) {
        CREATIVE_TABS.register(modBus);
    }
}
