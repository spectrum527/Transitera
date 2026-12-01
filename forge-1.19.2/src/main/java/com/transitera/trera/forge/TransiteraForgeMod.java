package com.transitera.trera.forge;

import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.client.TreraClient;
import com.transitera.trera.forge.compat.TreraTopCompat;
import com.transitera.trera.forge.network.TreraNetwork;
import com.transitera.trera.forge.world.LogisticsLevelManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Forge 1.19.2 entry point for Transitera ({@code trera}).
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

        if (FMLEnvironment.dist == Dist.CLIENT) {
            TreraClient.install(modBus);
        }
        LOGGER.info("Transitera (Forge 1.19.2) initialized.");
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(TreraNetwork::register);
    }
}
