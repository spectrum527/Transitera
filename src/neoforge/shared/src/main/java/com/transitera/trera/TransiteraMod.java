package com.transitera.trera;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.client.TreraClientSetup;
import com.transitera.trera.command.TreraCommands;
import com.transitera.trera.compat.TreraOptionalBridge;
import com.transitera.trera.compat.TreraTopCompat;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.item.OperationTerminalItem;
import com.transitera.trera.network.TreraNetwork;
import com.transitera.trera.platform.LogisticsChunkTickets;
import com.transitera.trera.world.LogisticsLevelManager;
import com.transitera.trera.world.TreraDataLoader;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main NeoForge entrypoint for Transitera ({@code trera}).
 */
@Mod(LogisticsConstants.MOD_ID)
public final class TransiteraMod {

    private static final Logger LOGGER = LoggerFactory.getLogger(TransiteraMod.class);

    public TransiteraMod(IEventBus modBus, Dist side) {
        TreraRegistries.install(modBus);
        LogisticsChunkTickets.install(modBus);
        TreraRegistries.registerCapabilities(modBus);
        TreraNetwork.install(modBus, side);
        TreraTopCompat.install(modBus);
        modBus.addListener(this::onCommonSetup);

        LogisticsLevelManager.install(NeoForge.EVENT_BUS);
        TreraDataLoader.install(NeoForge.EVENT_BUS);
        TreraCommands.install(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener(ServerStartingEvent.class, event -> TreraOptionalBridge.Loader.runServerStarting());

        if (side == Dist.CLIENT) {
            ClientEntry.install(modBus);
        }

        LOGGER.info("Transitera initialized (side={})", side);
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            OperationTerminalItem.registerEuAdapter(TreraRegistries.OPERATION_TERMINAL_ITEM.get());
            int discovered = TransiteraApi.discoverExtensions((providerId, err) ->
                    LOGGER.warn("Transitera SPI extension '{}' failed during startup: {}", providerId, err.toString()));
            if (discovered > 0) {
                LOGGER.info("Discovered {} Transitera SPI extension(s): {}", discovered, TransiteraApi.loadedExtensionIds());
            }
            TreraOptionalBridge.Loader.runCommonSetup();
        });
    }

    private static final class ClientEntry {
        private static void install(IEventBus modBus) {
            TreraClientSetup.install(modBus);
        }
    }
}
