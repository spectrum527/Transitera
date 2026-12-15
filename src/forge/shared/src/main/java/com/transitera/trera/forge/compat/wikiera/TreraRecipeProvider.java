package com.transitera.trera.forge.compat.wikiera;

import com.transitera.trera.core.LogisticsConstants;
import com.wikiera.core.api.EraRecipeProvider;
import com.wikiera.core.model.WikiBlock;
import com.wikiera.core.model.WikiItemStack;
import com.wikiera.core.model.WikiMachineRecipe;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Optional Wikiera ({@code wikiera}) {@link EraRecipeProvider} Java SPI exposing Transitera's
 * 13 canonical crafting recipes to Wikiera's in-game recipe and "Uses" viewer.
 *
 * <p>Registered via {@code META-INF/services/com.wikiera.core.api.EraRecipeProvider} and strictly
 * isolated inside {@code compat/wikiera/}.
 */
public final class TreraRecipeProvider implements EraRecipeProvider {

    private static final String PROVIDER_ID = "trera:crafting";
    private static final String WORKBENCH_ID = "minecraft:crafting_table";
    private static final String WORKBENCH_NAME = "Crafting Table";

    private static final List<WikiMachineRecipe> RECIPES = buildRecipes();

    @Override
    public String id() {
        return PROVIDER_ID;
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForOutput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        List<WikiMachineRecipe> out = new ArrayList<>();
        for (WikiMachineRecipe recipe : RECIPES) {
            if (recipe.produces(norm)) {
                out.add(recipe);
            }
        }
        return out;
    }

    @Override
    public List<WikiMachineRecipe> getRecipesForInput(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return List.of();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        List<WikiMachineRecipe> out = new ArrayList<>();
        for (WikiMachineRecipe recipe : RECIPES) {
            if (recipe.consumes(norm)) {
                out.add(recipe);
            }
        }
        return out;
    }

    private static List<WikiMachineRecipe> buildRecipes() {
        List<WikiMachineRecipe> list = new ArrayList<>(13);
        // 1. Smart Port
        list.add(crafting(
                LogisticsConstants.SMART_PORT_ID,
                mapOf(
                        "mhera:electronic_circuit", 4,
                        "mhera:machine", 1,
                        "mhera:iron_plate", 2,
                        "minecraft:hopper", 1,
                        "mhera:re_battery", 1
                )
        ));
        // 2. Electric Smart Cargo Boat
        list.add(crafting(
                LogisticsConstants.ELECTRIC_CARGO_BOAT_ID,
                mapOf(
                        "minecraft:chest", 2,
                        "mhera:electronic_circuit", 1,
                        "mhera:iron_plate", 4,
                        "mhera:electric_boat", 1,
                        "mhera:electric_motor", 1
                )
        ));
        // 3. Cargo Station
        list.add(crafting(
                LogisticsConstants.CARGO_STATION_ID,
                mapOf(
                        "mhera:advanced_circuit", 2,
                        "mhera:frequency_transmitter", 1,
                        "mhera:steel_plate", 2,
                        "mhera:advanced_machine", 1,
                        "minecraft:hopper", 2,
                        "mhera:energy_crystal", 1
                )
        ));
        // 4. Transport Drone
        list.add(crafting(
                LogisticsConstants.TRANSPORT_DRONE_ID,
                mapOf(
                        "mhera:iron_rotor_blade", 4,
                        "mhera:electronic_circuit", 1,
                        "mhera:electric_motor", 2,
                        "minecraft:chest", 1,
                        "mhera:carbon_plate", 1
                )
        ));
        // 5. Heavy Transport Drone
        list.add(crafting(
                LogisticsConstants.HEAVY_TRANSPORT_DRONE_ID,
                mapOf(
                        "mhera:carbon_rotor_blade", 2,
                        "mhera:advanced_circuit", 1,
                        "minecraft:chest", 2,
                        LogisticsConstants.TRANSPORT_DRONE_ID, 1,
                        "mhera:alloy", 2,
                        "mhera:electric_motor", 1
                )
        ));
        // 6. RF Chip I
        list.add(crafting(
                LogisticsConstants.RF_CHIP_1_ID,
                mapOf(
                        "mhera:insulated_copper_cable", 4,
                        "mhera:frequency_transmitter", 1,
                        "mhera:electronic_circuit", 2,
                        "minecraft:redstone", 1,
                        "mhera:copper_plate", 1
                )
        ));
        // 7. RF Chip II
        list.add(crafting(
                LogisticsConstants.RF_CHIP_2_ID,
                mapOf(
                        "mhera:insulated_gold_cable", 4,
                        "mhera:advanced_circuit", 1,
                        "mhera:gold_plate", 2,
                        LogisticsConstants.RF_CHIP_1_ID, 1,
                        "minecraft:ender_pearl", 1
                )
        ));
        // 8. RF Chip III
        list.add(crafting(
                LogisticsConstants.RF_CHIP_3_ID,
                mapOf(
                        "mhera:glass_fibre_cable", 4,
                        "mhera:advanced_circuit", 1,
                        "mhera:carbon_plate", 2,
                        LogisticsConstants.RF_CHIP_2_ID, 1,
                        "mhera:lapotron_crystal", 1
                )
        ));
        // 9. Chunk Loading Upgrade
        list.add(crafting(
                LogisticsConstants.UPGRADE_CHUNK_LOADING,
                mapOf(
                        "mhera:alloy", 4,
                        "mhera:insulated_gold_cable", 1,
                        "mhera:advanced_circuit", 2,
                        "mhera:chunk_loader", 1,
                        "minecraft:ender_eye", 1
                )
        ));
        // 10. Communication Base Station
        list.add(crafting(
                LogisticsConstants.COMM_BASE_STATION_ID,
                mapOf(
                        "mhera:electronic_circuit", 2,
                        "mhera:frequency_transmitter", 1,
                        "mhera:iron_plate", 2,
                        "mhera:machine", 1,
                        "mhera:insulated_copper_cable", 2,
                        "mhera:re_battery", 1
                )
        ));
        // 11. Operation Terminal
        list.add(crafting(
                LogisticsConstants.OPERATION_TERMINAL_ID,
                mapOf(
                        "mhera:iron_plate", 2,
                        "minecraft:glass_pane", 1,
                        "mhera:electronic_circuit", 2,
                        "mhera:frequency_transmitter", 1,
                        "mhera:insulated_copper_cable", 2,
                        "mhera:re_battery", 1
                )
        ));
        list.add(crafting(LogisticsConstants.UPGRADE_DIMENSION_RIFT, mapOf(
                "mhera:alloy", 4, "minecraft:ender_eye", 1, "mhera:advanced_circuit", 2,
                LogisticsConstants.RF_CHIP_3_ID, 1, "mhera:lapotron_crystal", 1)));
        list.add(crafting(LogisticsConstants.UPGRADE_SIGNAL_AMPLIFIER, mapOf(
                "mhera:insulated_gold_cable", 4, "mhera:frequency_transmitter", 2,
                "mhera:gold_plate", 2, "mhera:advanced_circuit", 1)));
        return List.copyOf(list);
    }

    private static WikiMachineRecipe crafting(String outputId, Map<String, Integer> ingredients) {
        List<WikiItemStack> inputs = new ArrayList<>(ingredients.size());
        for (Map.Entry<String, Integer> entry : ingredients.entrySet()) {
            inputs.add(WikiItemStack.of(entry.getKey(), entry.getValue()));
        }
        return new WikiMachineRecipe(
                WORKBENCH_ID,
                WORKBENCH_NAME,
                inputs,
                List.of(WikiItemStack.of(outputId, 1)),
                0,
                0,
                "",
                "",
                WikiBlock.ProgressStyle.ARROW,
                "FE"
        );
    }

    private static Map<String, Integer> mapOf(Object... pairs) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put((String) pairs[i], (Integer) pairs[i + 1]);
        }
        return map;
    }
}
