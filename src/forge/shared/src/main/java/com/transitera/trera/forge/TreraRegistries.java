package com.transitera.trera.forge;

import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.block.CargoStationBlock;
import com.transitera.trera.forge.block.CargoStationBlockEntity;
import com.transitera.trera.forge.block.CommBaseStationBlock;
import com.transitera.trera.forge.block.CommBaseStationBlockEntity;
import com.transitera.trera.forge.block.EnergyStationBlockEntity;
import com.transitera.trera.forge.block.SmartPortBlock;
import com.transitera.trera.forge.block.SmartPortBlockEntity;
import com.transitera.trera.forge.entity.CargoDroneEntity;
import com.transitera.trera.forge.entity.ElectricCargoBoatEntity;
import com.transitera.trera.forge.gui.CargoStationMenu;
import com.transitera.trera.forge.gui.ElectricCargoBoatMenu;
import com.transitera.trera.forge.gui.SmartPortMenu;
import com.transitera.trera.forge.item.ElectricCargoBoatItem;
import com.transitera.trera.forge.item.OperationTerminalItem;
import com.transitera.trera.forge.item.TreraBlockItem;
import com.transitera.trera.forge.item.TreraTooltipItem;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Canonical Forge registries for all Transitera blocks, block entities, entities,
 * items, menus, and creative mode tab across Forge 1.19.2 and 1.20.1.
 */
public final class TreraRegistries {

    private TreraRegistries() {
    }

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, LogisticsConstants.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, LogisticsConstants.MOD_ID);
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, LogisticsConstants.MOD_ID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, LogisticsConstants.MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, LogisticsConstants.MOD_ID);

    // --- Blocks (3) ---

    public static final RegistryObject<Block> SMART_PORT_BLOCK =
            BLOCKS.register("smart_port", SmartPortBlock::new);

    public static final RegistryObject<Block> CARGO_STATION_BLOCK =
            BLOCKS.register("cargo_station", CargoStationBlock::new);

    public static final RegistryObject<Block> ENERGY_STATION_BLOCK =
            BLOCKS.register("energy_station", CargoStationBlock::new);

    public static final RegistryObject<Block> COMM_BASE_STATION_BLOCK =
            BLOCKS.register("comm_base_station", CommBaseStationBlock::new);

    // --- Block Entities (3) ---

    public static final RegistryObject<BlockEntityType<SmartPortBlockEntity>> SMART_PORT_BE =
            BLOCK_ENTITIES.register("smart_port", () ->
                    BlockEntityType.Builder.of(SmartPortBlockEntity::new, SMART_PORT_BLOCK.get()).build(null));

    public static final RegistryObject<BlockEntityType<CargoStationBlockEntity>> CARGO_STATION_BE =
            BLOCK_ENTITIES.register("cargo_station", () ->
                    BlockEntityType.Builder.of(CargoStationBlockEntity::new, CARGO_STATION_BLOCK.get()).build(null));

    public static final RegistryObject<BlockEntityType<CargoStationBlockEntity>> ENERGY_STATION_BE =
            BLOCK_ENTITIES.register("energy_station", () ->
                    BlockEntityType.Builder.<CargoStationBlockEntity>of(EnergyStationBlockEntity::new, ENERGY_STATION_BLOCK.get()).build(null));

    public static final RegistryObject<BlockEntityType<CommBaseStationBlockEntity>> COMM_BASE_STATION_BE =
            BLOCK_ENTITIES.register("comm_base_station", () ->
                    BlockEntityType.Builder.of(CommBaseStationBlockEntity::new, COMM_BASE_STATION_BLOCK.get()).build(null));

    // --- Entities (2) ---

    public static final RegistryObject<EntityType<ElectricCargoBoatEntity>> ELECTRIC_CARGO_BOAT_ENTITY =
            ENTITIES.register("electric_cargo_boat", () ->
                    EntityType.Builder.<ElectricCargoBoatEntity>of(ElectricCargoBoatEntity::new, MobCategory.MISC)
                            .sized(1.375F, 0.5625F)
                            .clientTrackingRange(10)
                            .updateInterval(3)
                            .build(LogisticsConstants.ELECTRIC_CARGO_BOAT_ID));

    public static final RegistryObject<EntityType<CargoDroneEntity>> CARGO_DRONE_ENTITY =
            ENTITIES.register("cargo_drone", () ->
                    EntityType.Builder.<CargoDroneEntity>of(CargoDroneEntity::new, MobCategory.MISC)
                            .sized(0.85F, 0.65F)
                            .clientTrackingRange(12)
                            .updateInterval(1)
                            .build(LogisticsConstants.CARGO_DRONE_ENTITY_ID));

    // --- Items (13: 3 BlockItems + 10 Items) ---

    public static final RegistryObject<Item> SMART_PORT_ITEM =
            ITEMS.register("smart_port", () -> new TreraBlockItem(
                    SMART_PORT_BLOCK.get(),
                    tabProps(),
                    "tooltip.trera.electrical.lv"
            ));

    public static final RegistryObject<Item> CARGO_STATION_ITEM =
            ITEMS.register("cargo_station", () -> new TreraBlockItem(
                    CARGO_STATION_BLOCK.get(),
                    tabProps(),
                    "tooltip.trera.electrical.lv"
            ));

    public static final RegistryObject<Item> ENERGY_STATION_ITEM =
            ITEMS.register("energy_station", () -> new TreraBlockItem(
                    ENERGY_STATION_BLOCK.get(),
                    tabProps(),
                    "tooltip.trera.electrical.bidirectional"
            ));

    public static final RegistryObject<Item> COMM_BASE_STATION_ITEM =
            ITEMS.register("comm_base_station", () -> new TreraBlockItem(
                    COMM_BASE_STATION_BLOCK.get(),
                    tabProps(),
                    "tooltip.trera.electrical.lv"
            ));

    public static final RegistryObject<Item> OPERATION_TERMINAL_ITEM =
            ITEMS.register("operation_terminal", () -> ForgeCompat.createOperationTerminalItem(tabProps().stacksTo(1)));

    public static final RegistryObject<Item> ELECTRIC_CARGO_BOAT_ITEM =
            ITEMS.register("electric_cargo_boat", () -> new ElectricCargoBoatItem(tabProps().stacksTo(1)));

    public static final RegistryObject<Item> TRANSPORT_DRONE_ITEM =
            ITEMS.register("transport_drone", () -> new TreraTooltipItem(
                    tabProps().stacksTo(1)
            ));

    public static final RegistryObject<Item> HEAVY_TRANSPORT_DRONE_ITEM =
            ITEMS.register("heavy_transport_drone", () -> new TreraTooltipItem(
                    tabProps().stacksTo(1)
            ));

    public static final RegistryObject<Item> RF_CHIP_1_ITEM =
            ITEMS.register("rf_chip_1", () -> new TreraTooltipItem(
                    tabProps().stacksTo(1),
                    "tooltip.trera.rf_chip_1.line1"
            ));

    public static final RegistryObject<Item> RF_CHIP_2_ITEM =
            ITEMS.register("rf_chip_2", () -> new TreraTooltipItem(
                    tabProps().stacksTo(1),
                    "tooltip.trera.rf_chip_2.line1"
            ));

    public static final RegistryObject<Item> RF_CHIP_3_ITEM =
            ITEMS.register("rf_chip_3", () -> new TreraTooltipItem(
                    tabProps().stacksTo(1),
                    "tooltip.trera.rf_chip_3.line1"
            ));

    public static final RegistryObject<Item> CHUNK_LOADING_UPGRADE_ITEM =
            ITEMS.register("chunk_loading_upgrade", () -> new TreraTooltipItem(
                    tabProps().stacksTo(16)
            ));

    public static final RegistryObject<Item> DIMENSION_RIFT_UPGRADE_ITEM =
            ITEMS.register("dimension_rift_upgrade", () -> new TreraTooltipItem(
                    tabProps().stacksTo(1), "tooltip.trera.dimension_rift_upgrade.line1"
            ));

    public static final RegistryObject<Item> SIGNAL_AMPLIFIER_UPGRADE_ITEM =
            ITEMS.register("signal_amplifier_upgrade", () -> new TreraTooltipItem(
                    tabProps().stacksTo(4), "tooltip.trera.signal_amplifier_upgrade.line1"
            ));

    // --- Menus (3) ---

    public static final RegistryObject<MenuType<SmartPortMenu>> SMART_PORT_MENU =
            MENUS.register("smart_port", () -> IForgeMenuType.create(SmartPortMenu::new));

    public static final RegistryObject<MenuType<CargoStationMenu>> CARGO_STATION_MENU =
            MENUS.register("cargo_station", () -> IForgeMenuType.create(CargoStationMenu::new));

    public static final RegistryObject<MenuType<CargoStationMenu>> ENERGY_STATION_MENU =
            MENUS.register("energy_station", () -> IForgeMenuType.create(CargoStationMenu::energy));

    public static final RegistryObject<MenuType<ElectricCargoBoatMenu>> ELECTRIC_CARGO_BOAT_MENU =
            MENUS.register("electric_cargo_boat", () -> IForgeMenuType.create(ElectricCargoBoatMenu::new));

    private static Item.Properties tabProps() {
        return ForgeCompat.itemProperties();
    }

    /** Registers all deferred registries on the Forge mod event bus. */
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        MENUS.register(modBus);
        ForgeCompat.registerCreativeTab(modBus);
    }
}
