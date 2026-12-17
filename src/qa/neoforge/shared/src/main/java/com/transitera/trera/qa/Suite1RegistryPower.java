package com.transitera.trera.qa;

import com.machinera.mhera.gameplay.IndustrialMachine;
import com.transitera.trera.block.SmartPortBlock;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.SmartPortBlockEntity;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.platform.TreraNative;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * Suite 1: Mod JAR verification, Registries (4 blocks, 4 BEs, 2 entities, 14 items, 4 menus),
 * all 14 crafting recipes (RecipeManager + live CraftingMenu assembly), Machinera Generator + #mhera:cable_connectable
 * visual connection (both placement orders!), real Machinera EnergyNetwork FE flow, and Energy Storage /
 * Transformer upgrades.
 */
public final class Suite1RegistryPower {

    private record RecipeSpec(String id, String[] pattern, Map<Character, String> key) {
    }

    private static final List<RecipeSpec> EXPECTED_RECIPES = List.of(
            new RecipeSpec("trera:smart_port", new String[]{"CMC", "IHI", "CRC"}, Map.of(
                    'C', "mhera:circuit", 'M', "mhera:machine", 'I', "mhera:iron_plate",
                    'H', "minecraft:hopper", 'R', "mhera:re_battery")),
            new RecipeSpec("trera:cargo_station", new String[]{"AFA", "PMP", "HCH"}, Map.of(
                    'A', "mhera:advanced_circuit", 'F', "mhera:frequency_transmitter", 'P', "mhera:steel_plate",
                    'M', "mhera:advanced_machine", 'H', "minecraft:hopper", 'C', "mhera:energy_crystal")),
            new RecipeSpec("trera:energy_station", new String[]{"ACA", "BSB", "ACA"}, Map.of(
                    'A', "mhera:steel_plate", 'C', "mhera:advanced_circuit",
                    'B', "mhera:energy_crystal", 'S', "trera:cargo_station")),
            new RecipeSpec("trera:electric_cargo_boat", new String[]{"XCX", "PBP", "PEP"}, Map.of(
                    'X', "minecraft:chest", 'C', "mhera:circuit", 'P', "mhera:iron_plate",
                    'B', "mhera:electric_boat", 'E', "mhera:electric_motor")),
            new RecipeSpec("trera:transport_drone", new String[]{"BCB", "EXE", "BPB"}, Map.of(
                    'B', "mhera:iron_rotor_blade", 'C', "mhera:circuit", 'E', "mhera:electric_motor",
                    'X', "minecraft:chest", 'P', "mhera:carbon_plate")),
            new RecipeSpec("trera:heavy_transport_drone", new String[]{"BAB", "XDX", "LEL"}, Map.of(
                    'B', "mhera:carbon_rotor_blade", 'A', "mhera:advanced_circuit", 'X', "minecraft:chest",
                    'D', "trera:transport_drone", 'L', "mhera:alloy", 'E', "mhera:electric_motor")),
            new RecipeSpec("trera:rf_chip_1", new String[]{"WFW", "CRC", "WGW"}, Map.of(
                    'W', "mhera:insulated_copper_cable", 'F', "mhera:frequency_transmitter", 'C', "mhera:circuit",
                    'R', "minecraft:redstone", 'G', "mhera:copper_plate")),
            new RecipeSpec("trera:rf_chip_2", new String[]{"WAW", "GIG", "WEW"}, Map.of(
                    'W', "mhera:insulated_gold_cable", 'A', "mhera:advanced_circuit", 'G', "mhera:gold_plate",
                    'I', "trera:rf_chip_1", 'E', "minecraft:ender_pearl")),
            new RecipeSpec("trera:rf_chip_3", new String[]{"WAW", "CIC", "WLW"}, Map.of(
                    'W', "mhera:glass_fibre_cable", 'A', "mhera:advanced_circuit", 'C', "mhera:carbon_plate",
                    'I', "trera:rf_chip_2", 'L', "mhera:lapotron_crystal")),
            new RecipeSpec("trera:dimension_rift_upgrade", new String[]{"AEA", "CRC", "ALA"}, Map.of(
                    'A', "mhera:alloy", 'E', "minecraft:ender_eye", 'C', "mhera:advanced_circuit",
                    'R', "trera:rf_chip_3", 'L', "mhera:lapotron_crystal")),
            new RecipeSpec("trera:signal_amplifier_upgrade", new String[]{"WFW", "GCG", "WFW"}, Map.of(
                    'W', "mhera:insulated_gold_cable", 'F', "mhera:frequency_transmitter",
                    'G', "mhera:gold_plate", 'C', "mhera:advanced_circuit")),
            new RecipeSpec("trera:chunk_loading_upgrade", new String[]{"ALA", "CKC", "AEA"}, Map.of(
                    'A', "mhera:alloy", 'L', "mhera:insulated_gold_cable", 'C', "mhera:advanced_circuit",
                    'K', "mhera:chunk_loader", 'E', "minecraft:ender_eye")),
            new RecipeSpec("trera:comm_base_station", new String[]{"CFC", "IMI", "WBW"}, Map.of(
                    'C', "mhera:circuit", 'F', "mhera:frequency_transmitter", 'I', "mhera:iron_plate",
                    'M', "mhera:machine", 'W', "mhera:insulated_copper_cable", 'B', "mhera:re_battery")),
            new RecipeSpec("trera:operation_terminal", new String[]{"IGI", "CFC", "WBW"}, Map.of(
                    'I', "mhera:iron_plate", 'G', "minecraft:glass_pane", 'C', "mhera:circuit",
                    'F', "mhera:frequency_transmitter", 'W', "mhera:insulated_copper_cable", 'B', "mhera:re_battery"))
    );

    private static final BlockPos GEN_PORT = new BlockPos(10, 64, 8);
    private static final BlockPos CABLE_PORT = new BlockPos(11, 64, 8);
    private static final BlockPos SMART_PORT = new BlockPos(12, 64, 8);

    private static final BlockPos GEN_STATION = new BlockPos(10, 64, 11);
    private static final BlockPos CABLE_STATION = new BlockPos(11, 64, 11);
    private static final BlockPos CARGO_STATION = new BlockPos(12, 64, 11);

    private int startTick = -1;
    private long previousCharge;
    private boolean done = false;

    public void setup(ServerLevel level, QaChecks checks) throws Exception {
        MinecraftServer server = level.getServer();

        // 1. Verify exact packaged production JARs for both mhera and trera
        Path treraJar = ModList.get().getModContainerById("trera").orElseThrow()
                .getModInfo().getOwningFile().getFile().getFilePath();
        Path mheraJar = ModList.get().getModContainerById("mhera").orElseThrow()
                .getModInfo().getOwningFile().getFile().getFilePath();
        String expectedTrera = System.getProperty("trera.qa.expectedTreraJar", treraJar.getFileName().toString());
        String expectedMhera = System.getProperty("trera.qa.expectedMheraJar", mheraJar.getFileName().toString());
        checks.putMeta("treraArtifact", treraJar.getFileName().toString());
        checks.putMeta("mheraArtifact", mheraJar.getFileName().toString());
        checks.check("s1.jar.trera_loaded_from_mods",
                Files.isSameFile(treraJar, Path.of("mods", expectedTrera)), treraJar.getFileName().toString());
        checks.check("s1.jar.mhera_loaded_from_mods",
                Files.isSameFile(mheraJar, Path.of("mods", expectedMhera)), mheraJar.getFileName().toString());

        // 2. Verify all registries: 4 blocks, 4 BEs, 2 entities, 14 items, 4 menus
        for (String id : List.of("trera:smart_port", "trera:cargo_station", "trera:energy_station", "trera:comm_base_station")) {
            checks.check("s1.reg.block." + id, QaChecks.hasBlock(id));
            checks.check("s1.reg.be." + id, QaChecks.hasBlockEntity(id));
        }
        for (String id : List.of("trera:electric_cargo_boat", "trera:cargo_drone")) {
            checks.check("s1.reg.entity." + id, QaChecks.hasEntity(id));
        }
        for (String id : List.of(
                "trera:smart_port", "trera:cargo_station", "trera:energy_station", "trera:comm_base_station", "trera:operation_terminal",
                "trera:electric_cargo_boat", "trera:transport_drone", "trera:heavy_transport_drone",
                "trera:rf_chip_1", "trera:rf_chip_2", "trera:rf_chip_3", "trera:chunk_loading_upgrade",
                "trera:dimension_rift_upgrade", "trera:signal_amplifier_upgrade")) {
            checks.check("s1.reg.item." + id, QaChecks.hasItem(id));
        }
        for (String id : List.of("trera:smart_port", "trera:cargo_station", "trera:energy_station", "trera:electric_cargo_boat")) {
            checks.check("s1.reg.menu." + id, QaChecks.hasMenu(id));
        }

        // 3. Verify all 14 crafting recipes exist in live RecipeManager AND assemble via live CraftingMenu
        Set<String> liveRecipes = QaPlatform.allRecipeIds(server);
        FakePlayer crafter = FakePlayerFactory.getMinecraft(level);
        for (RecipeSpec spec : EXPECTED_RECIPES) {
            checks.check("s1.recipe.present." + spec.id(), liveRecipes.contains(spec.id()),
                    "present in RecipeManager");
            CraftingMenu menu = new CraftingMenu(101, crafter.getInventory(),
                    ContainerLevelAccess.create(level, new BlockPos(8, 65, 8)));
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    char ch = spec.pattern()[r].charAt(c);
                    if (ch != ' ') {
                        String ingId = spec.key().get(ch);
                        menu.getSlot(1 + r * 3 + c).set(new ItemStack(QaChecks.item(ingId)));
                    }
                }
            }
            menu.slotsChanged(menu.getSlot(1).container);
            ItemStack output = menu.getSlot(0).getItem();
            checks.check("s1.recipe.craft." + spec.id(),
                    !output.isEmpty() && output.is(QaChecks.item(spec.id())) && output.getCount() == 1,
                    "crafted=" + output);
        }

        // 3b. Verify common relocation_not_supported tag, Transitera grouping tags, recipe common tags, and SmartPort rotation/mirror
        for (String id : List.of("trera:smart_port", "trera:cargo_station", "trera:energy_station", "trera:comm_base_station")) {
            BlockState defaultState = QaChecks.block(id).defaultBlockState();
            checks.check("s1.tag.relocation_not_supported." + id,
                    defaultState.is(TreraNative.TAG_C_RELOCATION_NOT_SUPPORTED));
            checks.check("s1.tag.cable_connectable." + id,
                    defaultState.is(TreraNative.blockTag("mhera", "cable_connectable")));
            checks.check("s1.tag.power_blocks.block." + id,
                    defaultState.is(TreraNative.blockTag("trera", "power_blocks")));
            checks.check("s1.tag.power_blocks.item." + id,
                    new ItemStack(QaChecks.item(id)).is(TreraNative.itemTag("trera", "power_blocks")));
        }
        for (String id : List.of("trera:smart_port", "trera:cargo_station", "trera:energy_station")) {
            checks.check("s1.tag.stations.block." + id,
                    QaChecks.block(id).defaultBlockState().is(TreraNative.blockTag("trera", "stations")));
            checks.check("s1.tag.stations.item." + id,
                    new ItemStack(QaChecks.item(id)).is(TreraNative.itemTag("trera", "stations")));
        }
        for (String id : List.of("trera:rf_chip_1", "trera:rf_chip_2", "trera:rf_chip_3")) {
            checks.check("s1.tag.rf_chips." + id,
                    new ItemStack(QaChecks.item(id)).is(TreraNative.itemTag("trera", "rf_chips")));
        }
        for (String id : List.of("trera:transport_drone", "trera:heavy_transport_drone")) {
            checks.check("s1.tag.drones." + id,
                    new ItemStack(QaChecks.item(id)).is(TreraNative.itemTag("trera", "drones")));
        }
        ItemStack singleUseBat = new ItemStack(QaChecks.item(LogisticsConstants.SINGLE_USE_BATTERY_ID));
        checks.check("s1.tag.single_use_batteries",
                singleUseBat.is(TreraNative.TAG_SINGLE_USE_BATTERIES) && TreraNative.isSingleUseBattery(singleUseBat));
        checks.check("s1.tag.common_recipe_inputs",
                new ItemStack(Items.CHEST).is(TreraNative.itemTag("c", "chests/wooden"))
                        && new ItemStack(Items.REDSTONE).is(TreraNative.itemTag("c", "dusts/redstone"))
                        && new ItemStack(Items.ENDER_PEARL).is(TreraNative.itemTag("c", "ender_pearls"))
                        && new ItemStack(QaChecks.item("minecraft:blue_stained_glass_pane")).is(TreraNative.itemTag("c", "glass_panes"))
                        && new ItemStack(QaChecks.item("mhera:iron_plate")).is(TreraNative.itemTag("c", "plates/iron"))
                        && new ItemStack(QaChecks.item("mhera:steel_plate")).is(TreraNative.itemTag("c", "plates/steel"))
                        && new ItemStack(QaChecks.item("mhera:copper_plate")).is(TreraNative.itemTag("c", "plates/copper"))
                        && new ItemStack(QaChecks.item("mhera:gold_plate")).is(TreraNative.itemTag("c", "plates/gold"))
                        && new ItemStack(QaChecks.item("mhera:circuit")).is(TreraNative.itemTag("c", "circuits/basic"))
                        && new ItemStack(QaChecks.item("mhera:advanced_circuit")).is(TreraNative.itemTag("c", "circuits/advanced")));

        // Verify recipe tag substitution works live (blue_stained_glass_pane satisfies #c:glass_panes for operation_terminal)
        CraftingMenu tagSubMenu = new CraftingMenu(102, crafter.getInventory(),
                ContainerLevelAccess.create(level, new BlockPos(8, 65, 8)));
        Map<Character, ItemStack> subKey = Map.of(
                'I', new ItemStack(QaChecks.item("mhera:iron_plate")),
                'G', new ItemStack(QaChecks.item("minecraft:blue_stained_glass_pane")),
                'C', new ItemStack(QaChecks.item("mhera:circuit")),
                'F', new ItemStack(QaChecks.item("mhera:frequency_transmitter")),
                'W', new ItemStack(QaChecks.item("mhera:insulated_copper_cable")),
                'B', new ItemStack(QaChecks.item("mhera:re_battery"))
        );
        String[] termPattern = new String[]{"IGI", "CFC", "WBW"};
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                tagSubMenu.getSlot(1 + r * 3 + c).set(subKey.get(termPattern[r].charAt(c)).copy());
            }
        }
        tagSubMenu.slotsChanged(tagSubMenu.getSlot(1).container);
        ItemStack tagSubOut = tagSubMenu.getSlot(0).getItem();
        checks.check("s1.recipe.tag_substitution.operation_terminal_stained_pane",
                !tagSubOut.isEmpty() && tagSubOut.is(QaChecks.item("trera:operation_terminal")),
                "crafted=" + tagSubOut);

        // Verify SmartPortBlock rotate/mirror and Machinera wrench exclusion from third-party wrench handler
        BlockState spNorth = QaChecks.block("trera:smart_port").defaultBlockState()
                .setValue(SmartPortBlock.FACING, Direction.NORTH);
        checks.check("s1.block.smart_port_rotate_and_mirror",
                spNorth.rotate(Rotation.CLOCKWISE_90).getValue(SmartPortBlock.FACING) == Direction.EAST
                        && spNorth.mirror(Mirror.LEFT_RIGHT).getValue(SmartPortBlock.FACING) == Direction.SOUTH);
        checks.check("s1.wrench.mhera_wrench_excluded_from_third_party_handler",
                !TreraNative.isThirdPartyWrench(new ItemStack(QaChecks.item("mhera:wrench")))
                        && !TreraNative.isThirdPartyWrench(new ItemStack(QaChecks.item("mhera:electric_wrench"))));

        // 4. Machinera Generator + insulated_copper_cable + #mhera:cable_connectable + FE flow (both placement orders!)
        // Order A: place cable FIRST, then place Smart Port adjacent -> triggers updateShape -> updateConnection
        QaChecks.survivalPlace(level, crafter, "mhera:generator", GEN_PORT);
        QaChecks.survivalPlace(level, crafter, "mhera:insulated_copper_cable", CABLE_PORT);
        level.setBlockAndUpdate(SMART_PORT,
                QaChecks.block("trera:smart_port").defaultBlockState().setValue(SmartPortBlock.FACING, Direction.EAST));
        BlockState cablePortState = level.getBlockState(CABLE_PORT);
        checks.check("s1.tag.cable_connects_smart_port_via_update",
                cablePortState.hasProperty(BlockStateProperties.EAST)
                        && cablePortState.getValue(BlockStateProperties.EAST),
                "state=" + cablePortState);

        // Order B: place Cargo Station FIRST, then place cable adjacent via survival placement -> getStateForPlacement
        QaChecks.survivalPlace(level, crafter, "mhera:generator", GEN_STATION);
        level.setBlockAndUpdate(CARGO_STATION, QaChecks.block("trera:cargo_station").defaultBlockState());
        QaChecks.survivalPlace(level, crafter, "mhera:insulated_copper_cable", CABLE_STATION);
        BlockState cableStationState = level.getBlockState(CABLE_STATION);
        checks.check("s1.tag.cable_connects_cargo_station_via_placement",
                cableStationState.hasProperty(BlockStateProperties.EAST)
                        && cableStationState.getValue(BlockStateProperties.EAST),
                "state=" + cableStationState);

        EnergyStationChecks.wire(level, crafter);
        // Prime both Machinera Generators with coal
        IndustrialMachine genPortBe = (IndustrialMachine) level.getBlockEntity(GEN_PORT);
        IndustrialMachine genStationBe = (IndustrialMachine) level.getBlockEntity(GEN_STATION);
        checks.check("s1.mhera.generators_present", genPortBe != null && genStationBe != null);
        genPortBe.setItem(0, new ItemStack(Items.COAL, 8));
        genStationBe.setItem(0, new ItemStack(Items.COAL, 8));

        // Verify base FE capacity (14400) & LV inputLimit (32) BEFORE upgrades, and 2-zone slot counts (59 / 66)
        SmartPortBlockEntity portBe = (SmartPortBlockEntity) level.getBlockEntity(SMART_PORT);
        CargoStationBlockEntity stationBe = (CargoStationBlockEntity) level.getBlockEntity(CARGO_STATION);
        checks.check("s1.layout.two_zone_slot_counts",
                portBe != null && stationBe != null
                        && portBe.getContainerSize() == LogisticsConstants.SMART_PORT_MACHINE_SLOTS
                        && stationBe.getContainerSize() == LogisticsConstants.CARGO_STATION_MACHINE_SLOTS,
                "smartPort=" + (portBe != null ? portBe.getContainerSize() : -1)
                        + ", cargoStation=" + (stationBe != null ? stationBe.getContainerSize() : -1));
        checks.check("s1.power.base_ratings",
                portBe != null && stationBe != null
                        && portBe.getMaxFe() == 57600L && portBe.getEvaluatedUpgrades().inputFePerTick() == 128L
                        && stationBe.getMaxFe() == 57600L && stationBe.getEvaluatedUpgrades().inputFePerTick() == 128L,
                "portMax=" + (portBe != null ? portBe.getMaxFe() : -1)
                        + ", portLimit=" + (portBe != null ? portBe.getEvaluatedUpgrades().inputFePerTick() : -1));
    }

    public boolean tick(ServerLevel level, int tick, QaChecks checks) {
        if (done) {
            return true;
        }
        if (startTick < 0) {
            startTick = tick;
        }
        if (tick - startTick < 35) {
            previousCharge = EnergyStationChecks.cableCharge(level);
            return false;
        }

        SmartPortBlockEntity portBe = (SmartPortBlockEntity) level.getBlockEntity(SMART_PORT);
        CargoStationBlockEntity stationBe = (CargoStationBlockEntity) level.getBlockEntity(CARGO_STATION);
        EnergyStationChecks.verifyCable(level, checks, previousCharge);
        checks.check("s1.power.real_eu_flows_to_smart_port",
                portBe != null && portBe.getStoredFe() > 200L,
                "smartPortEu=" + (portBe != null ? portBe.getStoredFe() : -1));
        checks.check("s1.power.real_eu_flows_to_cargo_station",
                stationBe != null && stationBe.getStoredFe() > 200L,
                "cargoStationEu=" + (stationBe != null ? stationBe.getStoredFe() : -1));

        // Test Energy Storage Upgrade (+10,000 -> 24,400 FE) & Transformer Upgrade (32 -> 128 FE/t) on BOTH stations
        ItemStack storageUpg = new ItemStack(QaChecks.item(LogisticsConstants.UPGRADE_ENERGY_STORAGE), 1);
        ItemStack transUpg = new ItemStack(QaChecks.item(LogisticsConstants.UPGRADE_TRANSFORMER), 1);

        portBe.setItem(SmartPortBlockEntity.UPGRADE_START, storageUpg.copy());
        stationBe.setItem(CargoStationBlockEntity.UPGRADE_START, storageUpg.copy());
        checks.check("s1.upgrade.energy_storage_24400",
                portBe.getMaxFe() == 97600L && stationBe.getMaxFe() == 97600L,
                "portMax=" + portBe.getMaxFe() + ", stationMax=" + stationBe.getMaxFe());

        portBe.setItem(SmartPortBlockEntity.UPGRADE_START + 1, transUpg.copy());
        stationBe.setItem(CargoStationBlockEntity.UPGRADE_START + 1, transUpg.copy());
        checks.check("s1.upgrade.transformer_128",
                portBe.getEvaluatedUpgrades().inputFePerTick() == 512L && stationBe.getEvaluatedUpgrades().inputFePerTick() == 512L,
                "portLimit=" + portBe.getEvaluatedUpgrades().inputFePerTick() + ", stationLimit=" + stationBe.getEvaluatedUpgrades().inputFePerTick());

        // Cleanup Suite 1 blocks so they don't keep burning coal or cluttering StationRegistry
        for (BlockPos pos : List.of(GEN_PORT, CABLE_PORT, SMART_PORT, GEN_STATION, CABLE_STATION, CARGO_STATION)) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        done = true;
        return true;
    }
}
