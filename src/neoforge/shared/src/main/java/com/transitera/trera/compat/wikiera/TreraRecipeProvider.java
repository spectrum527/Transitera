package com.transitera.trera.compat.wikiera;

import com.transitera.trera.platform.TreraNative;
import com.wikiera.core.api.EraRecipeProvider;
import com.wikiera.core.model.WikiBlock;
import com.wikiera.core.model.WikiItemStack;
import com.wikiera.core.model.WikiMachineRecipe;
import java.util.ArrayList;
import java.util.List;

/**
 * Optional Wikiera {@link EraRecipeProvider} Java SPI exposing all 13 Transitera crafting recipes
 * dynamically to the in-game encyclopedia. Strictly isolated inside {@code compat/wikiera/}.
 */
public final class TreraRecipeProvider implements EraRecipeProvider {

    private static final String CRAFTING_TABLE_ID = "minecraft:crafting_table";
    private static final String CRAFTING_TABLE_NAME = "Crafting Table";

    private record IngredientSpec(String itemOrTag, String fallbackItemId, int count) {
        boolean isTag() {
            return itemOrTag.startsWith("#");
        }

        String tagPath() {
            return isTag() ? itemOrTag.substring(1) : "";
        }
    }

    private record CraftingRecipeDef(String outputItemId, int outputCount, List<IngredientSpec> ingredients) {
    }

    private static final List<CraftingRecipeDef> RECIPES = List.of(
            // 1. Smart Port: ["CMC", "IHI", "CRC"]
            new CraftingRecipeDef("trera:smart_port", 1, List.of(
                    tag("circuits/basic", "mhera:circuit", 4),
                    item("mhera:machine", 1),
                    tag("plates/iron", "mhera:iron_plate", 2),
                    item("minecraft:hopper", 1),
                    item("mhera:re_battery", 1)
            )),
            // 2. Electric Smart Cargo Boat: ["XCX", "PBP", "PEP"]
            new CraftingRecipeDef("trera:electric_cargo_boat", 1, List.of(
                    tag("chests/wooden", "minecraft:chest", 2),
                    tag("circuits/basic", "mhera:circuit", 1),
                    tag("plates/iron", "mhera:iron_plate", 4),
                    item("mhera:electric_boat", 1),
                    item("mhera:electric_motor", 1)
            )),
            // 3. Cargo Station: ["AFA", "PMP", "HCH"]
            new CraftingRecipeDef("trera:cargo_station", 1, List.of(
                    tag("circuits/advanced", "mhera:advanced_circuit", 2),
                    item("mhera:frequency_transmitter", 1),
                    tag("plates/steel", "mhera:steel_plate", 2),
                    item("mhera:advanced_machine", 1),
                    item("minecraft:hopper", 2),
                    item("mhera:energy_crystal", 1)
            )),
            new CraftingRecipeDef("trera:energy_station", 1, List.of(
                    tag("plates/steel", "mhera:steel_plate", 4),
                    tag("circuits/advanced", "mhera:advanced_circuit", 2),
                    item("mhera:energy_crystal", 2),
                    item("trera:cargo_station", 1)
            )),
            // 4. Transport Drone: ["BCB", "EXE", "BPB"]
            new CraftingRecipeDef("trera:transport_drone", 1, List.of(
                    item("mhera:iron_rotor_blade", 4),
                    tag("circuits/basic", "mhera:circuit", 1),
                    item("mhera:electric_motor", 2),
                    tag("chests/wooden", "minecraft:chest", 1),
                    item("mhera:carbon_plate", 1)
            )),
            // 5. Heavy Transport Drone: ["BAB", "XDX", "LEL"]
            new CraftingRecipeDef("trera:heavy_transport_drone", 1, List.of(
                    item("mhera:carbon_rotor_blade", 2),
                    tag("circuits/advanced", "mhera:advanced_circuit", 1),
                    tag("chests/wooden", "minecraft:chest", 2),
                    item("trera:transport_drone", 1),
                    item("mhera:alloy", 2),
                    item("mhera:electric_motor", 1)
            )),
            // 6. RF Chip Tier I: ["WFW", "CRC", "WGW"]
            new CraftingRecipeDef("trera:rf_chip_1", 1, List.of(
                    item("mhera:insulated_copper_cable", 4),
                    item("mhera:frequency_transmitter", 1),
                    tag("circuits/basic", "mhera:circuit", 2),
                    tag("dusts/redstone", "minecraft:redstone", 1),
                    tag("plates/copper", "mhera:copper_plate", 1)
            )),
            // 7. RF Chip Tier II: ["WAW", "GIG", "WEW"]
            new CraftingRecipeDef("trera:rf_chip_2", 1, List.of(
                    item("mhera:insulated_gold_cable", 4),
                    tag("circuits/advanced", "mhera:advanced_circuit", 1),
                    tag("plates/gold", "mhera:gold_plate", 2),
                    item("trera:rf_chip_1", 1),
                    tag("ender_pearls", "minecraft:ender_pearl", 1)
            )),
            // 8. RF Chip Tier III: ["WAW", "CIC", "WLW"]
            new CraftingRecipeDef("trera:rf_chip_3", 1, List.of(
                    item("mhera:glass_fibre_cable", 4),
                    tag("circuits/advanced", "mhera:advanced_circuit", 1),
                    item("mhera:carbon_plate", 2),
                    item("trera:rf_chip_2", 1),
                    item("mhera:lapotron_crystal", 1)
            )),
            // 9. Chunk Loading Upgrade: ["ALA", "CKC", "AEA"]
            new CraftingRecipeDef("trera:chunk_loading_upgrade", 1, List.of(
                    item("mhera:alloy", 4),
                    item("mhera:insulated_gold_cable", 1),
                    tag("circuits/advanced", "mhera:advanced_circuit", 2),
                    item("mhera:chunk_loader", 1),
                    item("minecraft:ender_eye", 1)
            )),
            new CraftingRecipeDef("trera:dimension_rift_upgrade", 1, List.of(
                    item("mhera:alloy", 4),
                    item("minecraft:ender_eye", 1),
                    tag("circuits/advanced", "mhera:advanced_circuit", 2),
                    item("trera:rf_chip_3", 1),
                    item("mhera:lapotron_crystal", 1)
            )),
            new CraftingRecipeDef("trera:signal_amplifier_upgrade", 1, List.of(
                    item("mhera:insulated_gold_cable", 4),
                    item("mhera:frequency_transmitter", 2),
                    tag("plates/gold", "mhera:gold_plate", 2),
                    tag("circuits/advanced", "mhera:advanced_circuit", 1)
            )),
            // 12. Communication Base Station: ["CFC", "IMI", "WBW"]
            new CraftingRecipeDef("trera:comm_base_station", 1, List.of(
                    tag("circuits/basic", "mhera:circuit", 2),
                    item("mhera:frequency_transmitter", 1),
                    tag("plates/iron", "mhera:iron_plate", 2),
                    item("mhera:machine", 1),
                    item("mhera:insulated_copper_cable", 2),
                    item("mhera:re_battery", 1)
            )),
            // 13. Operation Terminal: ["IGI", "CFC", "WBW"]
            new CraftingRecipeDef("trera:operation_terminal", 1, List.of(
                    tag("plates/iron", "mhera:iron_plate", 2),
                    tag("glass_panes", "minecraft:glass_pane", 1),
                    tag("circuits/basic", "mhera:circuit", 2),
                    item("mhera:frequency_transmitter", 1),
                    item("mhera:insulated_copper_cable", 2),
                    item("mhera:re_battery", 1)
            ))
    );

    private static IngredientSpec item(String itemId, int count) {
        return new IngredientSpec(itemId, itemId, count);
    }

    private static IngredientSpec tag(String commonPath, String fallbackItemId, int count) {
        return new IngredientSpec("#" + commonPath, fallbackItemId, count);
    }

    @Override
    public String id() {
        return "trera:crafting";
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForOutput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim();
        List<WikiMachineRecipe> results = new ArrayList<>();
        for (CraftingRecipeDef def : RECIPES) {
            if (def.outputItemId().equalsIgnoreCase(norm)) {
                results.add(toWikiRecipe(def));
            }
        }
        return results;
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForInput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim();
        List<WikiMachineRecipe> results = new ArrayList<>();
        for (CraftingRecipeDef def : RECIPES) {
            if (matchesAnyInput(def, norm)) {
                results.add(toWikiRecipe(def));
            }
        }
        return results;
    }

    private static boolean matchesAnyInput(CraftingRecipeDef def, String itemId) {
        for (IngredientSpec ing : def.ingredients()) {
            if (!ing.isTag()) {
                if (ing.itemOrTag().equalsIgnoreCase(itemId)) {
                    return true;
                }
            } else {
                if (ing.fallbackItemId().equalsIgnoreCase(itemId)) {
                    return true;
                }
                String path = ing.tagPath();
                if (TreraNative.itemIdHasTag(itemId, "c:" + path)
                        || TreraNative.itemIdHasTag(itemId, "forge:" + path)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static WikiMachineRecipe toWikiRecipe(CraftingRecipeDef def) {
        List<WikiItemStack> inputs = new ArrayList<>(def.ingredients().size());
        for (IngredientSpec ing : def.ingredients()) {
            inputs.add(WikiItemStack.of(resolveRepresentative(ing), ing.count()));
        }
        return new WikiMachineRecipe(
                CRAFTING_TABLE_ID,
                CRAFTING_TABLE_NAME,
                inputs,
                List.of(WikiItemStack.of(def.outputItemId(), def.outputCount())),
                0,
                0,
                "",
                "",
                WikiBlock.ProgressStyle.ARROW,
                "FE"
        );
    }

    private static String resolveRepresentative(IngredientSpec ing) {
        if (!ing.isTag()) {
            return ing.itemOrTag();
        }
        String path = ing.tagPath();
        String cFirst = TreraNative.findFirstItemIdForTag("c:" + path).orElse("");
        if (!cFirst.isBlank()) {
            return cFirst;
        }
        String forgeFirst = TreraNative.findFirstItemIdForTag("forge:" + path).orElse("");
        if (!forgeFirst.isBlank()) {
            return forgeFirst;
        }
        return ing.fallbackItemId();
    }
}
