package com.transitera.trera.forge.compat;

import com.transitera.trera.forge.TransiteraForgeMod;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import net.minecraftforge.fml.ModList;

/**
 * Zero-reflection coordinator invoking any optional {@link OptionalCompatModule} services compiled
 * into this JAR strictly when their {@link OptionalCompatModule#requiredModId()} is loaded.
 */
public final class TreraOptionalCompat {

    private static volatile List<OptionalCompatModule> discovered;

    private TreraOptionalCompat() {
    }

    private static List<OptionalCompatModule> modules() {
        List<OptionalCompatModule> cached = discovered;
        if (cached != null) {
            return cached;
        }
        List<OptionalCompatModule> loaded = new ArrayList<>();
        ServiceLoader<OptionalCompatModule> loader =
                ServiceLoader.load(OptionalCompatModule.class, TreraOptionalCompat.class.getClassLoader());
        var it = loader.iterator();
        while (true) {
            try {
                if (!it.hasNext()) {
                    break;
                }
                OptionalCompatModule module = it.next();
                if (module != null) {
                    loaded.add(module);
                }
            } catch (ServiceConfigurationError | LinkageError err) {
                TransiteraForgeMod.LOGGER.warn("Skipping unavailable optional compat module", err);
            }
        }
        discovered = List.copyOf(loaded);
        return discovered;
    }

    /** Runs {@link OptionalCompatModule#onCommonSetup()} for every loaded optional mod. */
    public static void onCommonSetup() {
        for (OptionalCompatModule module : modules()) {
            if (isLoaded(module.requiredModId())) {
                try {
                    module.onCommonSetup();
                } catch (Throwable t) {
                    TransiteraForgeMod.LOGGER.warn(
                            "Optional compat '{}' failed during common setup", module.requiredModId(), t);
                }
            }
        }
    }

    /** Runs {@link OptionalCompatModule#onServerStarting()} for every loaded optional mod. */
    public static void onServerStarting() {
        for (OptionalCompatModule module : modules()) {
            if (isLoaded(module.requiredModId())) {
                try {
                    module.onServerStarting();
                } catch (Throwable t) {
                    TransiteraForgeMod.LOGGER.warn(
                            "Optional compat '{}' failed during server start", module.requiredModId(), t);
                }
            }
        }
    }

    /** Runs {@link OptionalCompatModule#onReload()} for every loaded optional mod. */
    public static void onReload() {
        for (OptionalCompatModule module : modules()) {
            if (isLoaded(module.requiredModId())) {
                try {
                    module.onReload();
                } catch (Throwable t) {
                    TransiteraForgeMod.LOGGER.warn(
                            "Optional compat '{}' failed during reload", module.requiredModId(), t);
                }
            }
        }
    }

    private static boolean isLoaded(String modId) {
        return modId != null && !modId.isBlank() && ModList.get() != null && ModList.get().isLoaded(modId);
    }
}
