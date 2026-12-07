package com.transitera.trera.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reflection-free SPI bridge contract for optional third-party mod integrations (such as
 * Monetera {@code mnera}) whose concrete implementations live inside conditionally compiled
 * subpackages of {@code compat/}.
 *
 * <p>Core platform classes invoke {@link Loader} without importing any optional mod types.
 * Implementations are discovered via {@link ServiceLoader} and only activated when
 * {@link #targetModId()} is loaded at runtime.
 */
public interface TreraOptionalBridge {

    /** Mod ID that must be loaded at runtime before this bridge is activated. */
    String targetModId();

    /** Called during {@code FMLCommonSetupEvent} when {@link #targetModId()} is loaded. */
    default void onCommonSetup() {
    }

    /** Called during {@code ServerStartingEvent} when {@link #targetModId()} is loaded. */
    default void onServerStarting() {
    }

    /** Called after datapack/config reload when {@link #targetModId()} is loaded. */
    default void onReload() {
    }

    /** Cached {@link ServiceLoader} dispatcher for optional compatibility bridges. */
    final class Loader {

        private static final Logger LOGGER = LoggerFactory.getLogger(TreraOptionalBridge.class);
        private static volatile List<TreraOptionalBridge> cachedBridges;

        private Loader() {
        }

        private static List<TreraOptionalBridge> bridges() {
            List<TreraOptionalBridge> current = cachedBridges;
            if (current != null) {
                return current;
            }
            synchronized (Loader.class) {
                if (cachedBridges != null) {
                    return cachedBridges;
                }
                List<TreraOptionalBridge> loaded = new ArrayList<>();
                try {
                    ServiceLoader<TreraOptionalBridge> loader = ServiceLoader.load(
                            TreraOptionalBridge.class,
                            TreraOptionalBridge.class.getClassLoader()
                    );
                    for (TreraOptionalBridge bridge : loader) {
                        loaded.add(bridge);
                    }
                } catch (Throwable ex) {
                    LOGGER.warn("Failed to enumerate Transitera optional compat bridges: {}", ex.toString());
                }
                cachedBridges = List.copyOf(loaded);
                return cachedBridges;
            }
        }

        private static boolean isTargetLoaded(TreraOptionalBridge bridge) {
            String modId = bridge.targetModId();
            if (modId == null || modId.isBlank()) {
                return false;
            }
            try {
                return ModList.get() != null && ModList.get().isLoaded(modId);
            } catch (Throwable ignored) {
                return false;
            }
        }

        /** Activates all discovered optional bridges whose target mod is loaded during common setup. */
        public static void runCommonSetup() {
            for (TreraOptionalBridge bridge : bridges()) {
                if (!isTargetLoaded(bridge)) {
                    continue;
                }
                try {
                    bridge.onCommonSetup();
                } catch (Throwable ex) {
                    LOGGER.warn(
                            "Optional compat bridge for '{}' failed during common setup: {}",
                            bridge.targetModId(),
                            ex.toString()
                    );
                }
            }
        }

        /** Refreshes all discovered optional bridges whose target mod is loaded on server start. */
        public static void runServerStarting() {
            for (TreraOptionalBridge bridge : bridges()) {
                if (!isTargetLoaded(bridge)) {
                    continue;
                }
                try {
                    bridge.onServerStarting();
                } catch (Throwable ex) {
                    LOGGER.warn(
                            "Optional compat bridge for '{}' failed during server start: {}",
                            bridge.targetModId(),
                            ex.toString()
                    );
                }
            }
        }

        /** Refreshes all discovered optional bridges whose target mod is loaded after reload. */
        public static void runReload() {
            for (TreraOptionalBridge bridge : bridges()) {
                if (!isTargetLoaded(bridge)) {
                    continue;
                }
                try {
                    bridge.onReload();
                } catch (Throwable ex) {
                    LOGGER.warn(
                            "Optional compat bridge for '{}' failed during reload: {}",
                            bridge.targetModId(),
                            ex.toString()
                    );
                }
            }
        }
    }
}
