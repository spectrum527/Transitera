package com.transitera.trera.compat.monetera;

import com.monetera.mnera.api.MoneteraApi;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.compat.TreraOptionalBridge;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Optional Monetera ({@code mnera >= 4.0.0}) integration bridge.
 *
 * <p>Strictly isolated inside {@code compat/monetera/}. All {@link MoneteraApi} references live
 * inside {@link Impl} so enumerating or constructing this SPI class is 100% safe when Monetera is
 * absent at runtime.
 */
public final class TreraMoneteraBridge implements TreraOptionalBridge {

    public static final String MONETERA_MOD_ID = "mnera";
    private static final Logger LOGGER = LoggerFactory.getLogger(TreraMoneteraBridge.class);

    @Override
    public String targetModId() {
        return MONETERA_MOD_ID;
    }

    @Override
    public void onCommonSetup() {
        syncRegistration();
    }

    @Override
    public void onServerStarting() {
        syncRegistration();
    }

    @Override
    public void onReload() {
        syncRegistration();
    }

    /** Registers or unregisters Transitera's {@code LogisticsProvider} depending on runtime presence and config. */
    public static void syncRegistration() {
        if (ModList.get() == null || !ModList.get().isLoaded(MONETERA_MOD_ID)) {
            return;
        }
        try {
            if (TransiteraApi.config().enableMoneteraBridge()) {
                Impl.register();
                LOGGER.info(
                        "Registered Transitera LogisticsProvider '{}' (priority {}) with Monetera",
                        TreraMoneteraLogisticsProvider.PROVIDER_ID,
                        TreraMoneteraLogisticsProvider.PRIORITY
                );
            } else {
                Impl.unregister();
                LOGGER.info(
                        "Unregistered Transitera LogisticsProvider '{}' (disabled by config)",
                        TreraMoneteraLogisticsProvider.PROVIDER_ID
                );
            }
        } catch (Throwable ex) {
            LOGGER.warn("Failed to synchronize Transitera Monetera bridge: {}", ex.toString());
        }
    }

    private static final class Impl {
        private static final TreraMoneteraLogisticsProvider INSTANCE = new TreraMoneteraLogisticsProvider(id -> {
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                return 0;
            }
            var stack = com.transitera.trera.platform.TreraNative.stack(id, 1);
            return stack.isEmpty() ? 0 : stack.getMaxStackSize();
        });

        private static void register() {
            MoneteraApi.logistics().register(INSTANCE);
        }

        private static void unregister() {
            MoneteraApi.logistics().unregister(TreraMoneteraLogisticsProvider.PROVIDER_ID);
        }
    }
}
