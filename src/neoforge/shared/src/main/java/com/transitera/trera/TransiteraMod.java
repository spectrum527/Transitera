package com.transitera.trera;

import com.transitera.trera.client.TreraClientSetup;
import com.transitera.trera.compat.TreraTopCompat;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.network.TreraNetwork;
import com.transitera.trera.platform.LogisticsChunkTickets;
import com.transitera.trera.world.LogisticsLevelManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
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
        LogisticsLevelManager.install(NeoForge.EVENT_BUS);

        if (side == Dist.CLIENT) {
            ClientEntry.install(modBus);
        }

        LOGGER.info("Transitera initialized (side={})", side);
    }

    private static final class ClientEntry {
        private static void install(IEventBus modBus) {
            TreraClientSetup.install(modBus);
        }
    }
}
