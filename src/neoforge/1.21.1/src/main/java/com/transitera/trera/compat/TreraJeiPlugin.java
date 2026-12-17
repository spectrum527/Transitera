package com.transitera.trera.compat;

import com.transitera.trera.TreraRegistries;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.item.OperationTerminalItem;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * NeoForge 1.21.1 JEI plugin adding ingredient info pages for all Transitera stations,
 * vehicles, remote terminals, RF chips, and upgrades.
 */
@JeiPlugin
public final class TreraJeiPlugin implements IModPlugin {

    private static final ResourceLocation PLUGIN_UID = ResourceLocation.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID,
            "jei_plugin"
    );

    @Override
    public ResourceLocation getPluginUid() {
        return PLUGIN_UID;
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.SMART_PORT_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.smart_port")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.CARGO_STATION_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.cargo_station")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.ENERGY_STATION_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.energy_station")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.COMM_BASE_STATION_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.comm_base_station")
        );
        registration.addIngredientInfo(
                List.of(
                        new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get()),
                        OperationTerminalItem.createChargedStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get())
                ),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.operation_terminal")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.ELECTRIC_CARGO_BOAT_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.electric_cargo_boat")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.TRANSPORT_DRONE_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.transport_drone")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.HEAVY_TRANSPORT_DRONE_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.heavy_transport_drone")
        );
        registration.addIngredientInfo(
                List.of(
                        new ItemStack(TreraRegistries.RF_CHIP_1_ITEM.get()),
                        new ItemStack(TreraRegistries.RF_CHIP_2_ITEM.get()),
                        new ItemStack(TreraRegistries.RF_CHIP_3_ITEM.get())
                ),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.rf_chip")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.CHUNK_LOADING_UPGRADE_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.chunk_loading_upgrade")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.DIMENSION_RIFT_UPGRADE_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.dimension_rift_upgrade")
        );
        registration.addIngredientInfo(
                new ItemStack(TreraRegistries.SIGNAL_AMPLIFIER_UPGRADE_ITEM.get()),
                VanillaTypes.ITEM_STACK,
                Component.translatable("info.trera.signal_amplifier_upgrade")
        );
    }
}
