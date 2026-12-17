package com.transitera.trera;

import com.mojang.serialization.Codec;
import com.transitera.trera.block.CargoStationBlock;
import com.transitera.trera.block.CommBaseStationBlock;
import com.transitera.trera.block.SmartPortBlock;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.blockentity.EnergyStationBlockEntity;
import com.transitera.trera.blockentity.SmartPortBlockEntity;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.entity.CargoDroneEntity;
import com.transitera.trera.entity.ElectricCargoBoatEntity;
import com.transitera.trera.item.ElectricCargoBoatItem;
import com.transitera.trera.item.OperationTerminalItem;
import com.transitera.trera.menu.CargoStationMenu;
import com.transitera.trera.menu.ElectricCargoBoatMenu;
import com.transitera.trera.menu.SmartPortMenu;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.platform.TreraTooltipBlockItem;
import com.transitera.trera.platform.TreraTooltipItem;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Canonical NeoForge registries for all Transitera blocks, items, block entities, entities, menus,
 * and the Transitera creative tab.
 */
public final class TreraRegistries {

    private static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, LogisticsConstants.MOD_ID);
    /** Electrical balance of a single operation terminal in FE. */
    public static final Supplier<DataComponentType<Long>> FE = COMPONENTS.register("fe",
            () -> DataComponentType.<Long>builder().persistent(Codec.LONG)
                    .networkSynchronized(ByteBufCodecs.VAR_LONG).build());

    private static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(LogisticsConstants.MOD_ID);
    private static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(LogisticsConstants.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, LogisticsConstants.MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, LogisticsConstants.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, LogisticsConstants.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, LogisticsConstants.MOD_ID);

    // --- Blocks ---

    public static final DeferredBlock<SmartPortBlock> SMART_PORT_BLOCK = TreraNative.registerBlock(
            BLOCKS,
            "smart_port",
            SmartPortBlock::new,
            () -> Block.Properties.of()
                    .strength(3.5F, 8.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<CargoStationBlock> CARGO_STATION_BLOCK = TreraNative.registerBlock(
            BLOCKS,
            "cargo_station",
            CargoStationBlock::new,
            () -> Block.Properties.of()
                    .strength(4.0F, 10.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<CargoStationBlock> ENERGY_STATION_BLOCK = TreraNative.registerBlock(
            BLOCKS,
            "energy_station",
            CargoStationBlock::new,
            () -> Block.Properties.of()
                    .strength(4.0F, 10.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
    );

    public static final DeferredBlock<CommBaseStationBlock> COMM_BASE_STATION_BLOCK = TreraNative.registerBlock(
            BLOCKS,
            "comm_base_station",
            CommBaseStationBlock::new,
            () -> Block.Properties.of()
                    .strength(3.5F, 8.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()
    );

    // --- Items ---

    public static final DeferredItem<TreraTooltipBlockItem> SMART_PORT_ITEM = TreraNative.registerBlockItem(
            ITEMS,
            "smart_port",
            SMART_PORT_BLOCK,
            List.of("tooltip.trera.electrical.lv")
    );

    public static final DeferredItem<TreraTooltipBlockItem> CARGO_STATION_ITEM = TreraNative.registerBlockItem(
            ITEMS,
            "cargo_station",
            CARGO_STATION_BLOCK,
            List.of("tooltip.trera.electrical.lv")
    );

    public static final DeferredItem<TreraTooltipBlockItem> ENERGY_STATION_ITEM = TreraNative.registerBlockItem(
            ITEMS,
            "energy_station",
            ENERGY_STATION_BLOCK,
            List.of("tooltip.trera.electrical.bidirectional")
    );

    public static final DeferredItem<TreraTooltipBlockItem> COMM_BASE_STATION_ITEM = TreraNative.registerBlockItem(
            ITEMS,
            "comm_base_station",
            COMM_BASE_STATION_BLOCK,
            List.of("tooltip.trera.electrical.lv")
    );

    public static final DeferredItem<OperationTerminalItem> OPERATION_TERMINAL_ITEM = TreraNative.registerItem(
            ITEMS,
            "operation_terminal",
            props -> new OperationTerminalItem(
                    props.stacksTo(1),
                    List.of()
            ),
            Item.Properties::new
    );

    public static final DeferredItem<ElectricCargoBoatItem> ELECTRIC_CARGO_BOAT_ITEM = TreraNative.registerItem(
            ITEMS,
            "electric_cargo_boat",
            props -> new ElectricCargoBoatItem(
                    props.stacksTo(1),
                    List.of()
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> TRANSPORT_DRONE_ITEM = TreraNative.registerItem(
            ITEMS,
            "transport_drone",
            props -> new TreraTooltipItem(
                    props.stacksTo(1),
                    List.of()
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> HEAVY_TRANSPORT_DRONE_ITEM = TreraNative.registerItem(
            ITEMS,
            "heavy_transport_drone",
            props -> new TreraTooltipItem(
                    props.stacksTo(1),
                    List.of()
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> RF_CHIP_1_ITEM = TreraNative.registerItem(
            ITEMS,
            "rf_chip_1",
            props -> new TreraTooltipItem(
                    props.stacksTo(1),
                    List.of("tooltip.trera.rf_chip_1.line1")
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> RF_CHIP_2_ITEM = TreraNative.registerItem(
            ITEMS,
            "rf_chip_2",
            props -> new TreraTooltipItem(
                    props.stacksTo(1),
                    List.of("tooltip.trera.rf_chip_2.line1")
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> RF_CHIP_3_ITEM = TreraNative.registerItem(
            ITEMS,
            "rf_chip_3",
            props -> new TreraTooltipItem(
                    props.stacksTo(1),
                    List.of("tooltip.trera.rf_chip_3.line1")
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> CHUNK_LOADING_UPGRADE_ITEM = TreraNative.registerItem(
            ITEMS,
            "chunk_loading_upgrade",
            props -> new TreraTooltipItem(
                    props.stacksTo(16),
                    List.of()
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> DIMENSION_RIFT_UPGRADE_ITEM = TreraNative.registerItem(
            ITEMS,
            "dimension_rift_upgrade",
            props -> new TreraTooltipItem(
                    props.stacksTo(1),
                    List.of("tooltip.trera.dimension_rift_upgrade.line1")
            ),
            Item.Properties::new
    );

    public static final DeferredItem<TreraTooltipItem> SIGNAL_AMPLIFIER_UPGRADE_ITEM = TreraNative.registerItem(
            ITEMS,
            "signal_amplifier_upgrade",
            props -> new TreraTooltipItem(
                    props.stacksTo(4),
                    List.of("tooltip.trera.signal_amplifier_upgrade.line1")
            ),
            Item.Properties::new
    );

    // --- Block Entities ---

    public static final Supplier<BlockEntityType<SmartPortBlockEntity>> SMART_PORT_BE =
            BLOCK_ENTITIES.register(
                    "smart_port",
                    () -> TreraNative.createBlockEntityType(SmartPortBlockEntity::new, SMART_PORT_BLOCK.get())
            );

    public static final Supplier<BlockEntityType<CargoStationBlockEntity>> CARGO_STATION_BE =
            BLOCK_ENTITIES.register(
                    "cargo_station",
                    () -> TreraNative.createBlockEntityType(CargoStationBlockEntity::new, CARGO_STATION_BLOCK.get())
            );

    public static final Supplier<BlockEntityType<CargoStationBlockEntity>> ENERGY_STATION_BE =
            BLOCK_ENTITIES.register(
                    "energy_station",
                    () -> TreraNative.createBlockEntityType(EnergyStationBlockEntity::new, ENERGY_STATION_BLOCK.get())
            );

    public static final Supplier<BlockEntityType<CommBaseStationBlockEntity>> COMM_BASE_STATION_BE =
            BLOCK_ENTITIES.register(
                    "comm_base_station",
                    () -> TreraNative.createBlockEntityType(
                            CommBaseStationBlockEntity::new,
                            COMM_BASE_STATION_BLOCK.get()
                    )
            );

    // --- Entities (2) ---

    public static final Supplier<EntityType<ElectricCargoBoatEntity>> ELECTRIC_CARGO_BOAT_ENTITY =
            ENTITIES.register(
                    "electric_cargo_boat",
                    () -> TreraNative.createEntityType(
                            "electric_cargo_boat",
                            ElectricCargoBoatEntity::new,
                            1.375F,
                            0.5625F,
                            10,
                            1
                    )
            );

    public static final Supplier<EntityType<CargoDroneEntity>> CARGO_DRONE_ENTITY =
            ENTITIES.register(
                    "cargo_drone",
                    () -> TreraNative.createEntityType(
                            "cargo_drone",
                            CargoDroneEntity::new,
                            0.9F,
                            0.65F,
                            12,
                            1
                    )
            );

    // --- Menus ---

    public static final Supplier<MenuType<SmartPortMenu>> SMART_PORT_MENU =
            MENUS.register("smart_port", () -> IMenuTypeExtension.create(SmartPortMenu::new));

    public static final Supplier<MenuType<CargoStationMenu>> CARGO_STATION_MENU =
            MENUS.register("cargo_station", () -> IMenuTypeExtension.create(CargoStationMenu::new));

    public static final Supplier<MenuType<CargoStationMenu>> ENERGY_STATION_MENU =
            MENUS.register("energy_station", () -> IMenuTypeExtension.create(CargoStationMenu::energy));

    public static final Supplier<MenuType<ElectricCargoBoatMenu>> ELECTRIC_CARGO_BOAT_MENU =
            MENUS.register("electric_cargo_boat", () -> IMenuTypeExtension.create(ElectricCargoBoatMenu::new));

    // --- Creative Tab (1) ---

    public static final Supplier<CreativeModeTab> MAIN_TAB = TABS.register(
            "main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.trera.main"))
                    .icon(() -> new ItemStack(SMART_PORT_ITEM.get()))
                    .displayItems((params, output) -> {
                        output.accept(SMART_PORT_ITEM.get());
                        output.accept(CARGO_STATION_ITEM.get());
                        output.accept(ENERGY_STATION_ITEM.get());
                        output.accept(COMM_BASE_STATION_ITEM.get());
                        output.accept(OPERATION_TERMINAL_ITEM.get());
                        output.accept(OperationTerminalItem.createChargedStack(OPERATION_TERMINAL_ITEM.get()));
                        output.accept(ELECTRIC_CARGO_BOAT_ITEM.get());
                        output.accept(TRANSPORT_DRONE_ITEM.get());
                        output.accept(HEAVY_TRANSPORT_DRONE_ITEM.get());
                        output.accept(RF_CHIP_1_ITEM.get());
                        output.accept(RF_CHIP_2_ITEM.get());
                        output.accept(RF_CHIP_3_ITEM.get());
                        output.accept(CHUNK_LOADING_UPGRADE_ITEM.get());
                        output.accept(DIMENSION_RIFT_UPGRADE_ITEM.get());
                        output.accept(SIGNAL_AMPLIFIER_UPGRADE_ITEM.get());
                    })
                    .build()
    );

    private TreraRegistries() {
    }

    /** Attaches all DeferredRegisters to the mod event bus. */
    public static void install(IEventBus modBus) {
        COMPONENTS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        MENUS.register(modBus);
        TABS.register(modBus);
    }

    /** Registers sided block entity item and FE/FE energy capabilities on the mod event bus. */
    public static void registerCapabilities(IEventBus modBus) {
        TreraNative.registerCapabilities(
                modBus,
                SMART_PORT_BE,
                CARGO_STATION_BE,
                ENERGY_STATION_BE,
                COMM_BASE_STATION_BE,
                OPERATION_TERMINAL_ITEM::get
        );
    }
}
