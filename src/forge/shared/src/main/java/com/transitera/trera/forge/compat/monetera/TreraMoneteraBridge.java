package com.transitera.trera.forge.compat.monetera;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.forge.TransiteraForgeMod;
import com.transitera.trera.forge.compat.OptionalCompatModule;
import net.minecraftforge.fml.ModList;

/**
 * Optional soft-dependency bridge connecting Transitera ({@code trera}) with Monetera ({@code mnera})
 * strictly when Monetera is loaded at runtime.
 *
 * <p>Holds zero {@code com.monetera.mnera.*} references in its own bytecode so instantiating this
 * service via {@link java.util.ServiceLoader} when Monetera is absent never triggers classloading
 * of Monetera classes.
 */
public final class TreraMoneteraBridge implements OptionalCompatModule {

    public static final String MONETERA_MOD_ID = "mnera";

    @Override
    public String requiredModId() {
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

    /** Registers or unregisters Transitera's {@code LogisticsProvider} depending on runtime state and config. */
    public static void syncRegistration() {
        if (ModList.get() == null || !ModList.get().isLoaded(MONETERA_MOD_ID)) {
            return;
        }
        if (TransiteraApi.config().enableMoneteraBridge()) {
            TreraMoneteraLogisticsProvider.registerWithMonetera();
            TransiteraForgeMod.LOGGER.info(
                    "Registered Transitera LogisticsProvider '{}' with Monetera.",
                    TreraMoneteraLogisticsProvider.PROVIDER_ID
            );
        } else {
            TreraMoneteraLogisticsProvider.unregisterFromMonetera();
            TransiteraForgeMod.LOGGER.info(
                    "Monetera logistics bridge disabled by config; unregistered '{}'.",
                    TreraMoneteraLogisticsProvider.PROVIDER_ID
            );
        }
    }
}
