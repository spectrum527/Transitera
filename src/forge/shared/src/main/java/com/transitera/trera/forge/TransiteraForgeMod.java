package com.transitera.trera.forge;

import com.machinera.mhera.power.EuItems;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.client.TreraClient;
import com.transitera.trera.forge.command.TreraForgeCommand;
import com.transitera.trera.forge.compat.TreraOptionalCompat;
import com.transitera.trera.forge.compat.TreraTopCompat;
import com.transitera.trera.forge.data.TreraConfigLoader;
import com.transitera.trera.forge.data.TreraDataLoader;
import com.transitera.trera.forge.item.OperationTerminalItem;
import com.transitera.trera.forge.network.TreraNetwork;
import com.transitera.trera.forge.world.LogisticsLevelManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared Forge entry point for Transitera ({@code trera}) across Forge 1.19.2 and 1.20.1.
 */
@Mod(LogisticsConstants.MOD_ID)
public final class TransiteraForgeMod {

    public static final Logger LOGGER = LoggerFactory.getLogger(LogisticsConstants.MOD_ID);

    public TransiteraForgeMod(FMLJavaModLoadingContext context) {
        IEventBus modBus = context.getModEventBus();
        TreraRegistries.register(modBus);
        modBus.addListener(this::onCommonSetup);
        modBus.addListener(TreraTopCompat::onInterModEnqueue);

        MinecraftForge.EVENT_BUS.register(LogisticsLevelManager.class);
        MinecraftForge.EVENT_BUS.addListener(this::onAddReloadListeners);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            TreraClient.install(modBus);
        }
        LOGGER.info("Transitera (Forge {}) initialized.", ForgeCompat.mcVersion());
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            TreraNetwork.register();
            EuItems.registerAdapter(
                    TreraRegistries.OPERATION_TERMINAL_ITEM.get(),
                    OperationTerminalItem.createEuAdapter()
            );
            int discovered = TransiteraApi.discoverExtensions((id, err) ->
                    LOGGER.warn("Transitera extension '{}' failed during startup discovery", id, err));
            TreraConfigLoader.reload();
            TreraOptionalCompat.onCommonSetup();
            LOGGER.info("Transitera common setup complete (extensions={}).", discovered);
        });
    }

    private void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(TreraDataLoader.INSTANCE);
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        TreraForgeCommand.register(event.getDispatcher());
    }
}
