package com.transitera.trera.forge.compat;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Open, zero-HUD-dependency telemetry contract implemented by Transitera or third-party addon
 * {@link BlockEntity} classes (or registered externally via {@link Registry#registerBlockContributor})
 * and automatically displayed across Jade, WTHIT, and The One Probe.
 */
public interface TreraTelemetryProvider {

    /**
     * Appends live server-side HUD telemetry lines for this block entity.
     *
     * @param level current server level
     * @param out   mutable output list of localized components
     */
    void appendTreraTelemetry(ServerLevel level, List<Component> out);

    /**
     * Optional hook for custom compact NBT serialization alongside Jade/WTHIT payloads.
     */
    default void writeTreraTelemetryNbt(ServerLevel level, CompoundTag tag) {
    }

    /** External block-entity HUD telemetry contributor for addons not implementing {@link TreraTelemetryProvider}. */
    @FunctionalInterface
    interface BlockTelemetryContributor {
        void append(ServerLevel level, BlockEntity blockEntity, List<Component> out);
    }

    /** Thread-safe registry of external HUD telemetry contributors. */
    final class Registry {

        private static final List<BlockTelemetryContributor> BLOCK_CONTRIBUTORS = new CopyOnWriteArrayList<>();

        private Registry() {
        }

        /** Registers an external block-entity HUD telemetry contributor. */
        public static void registerBlockContributor(BlockTelemetryContributor contributor) {
            Objects.requireNonNull(contributor, "contributor must not be null");
            BLOCK_CONTRIBUTORS.add(contributor);
        }

        /** Unregisters a previously registered block-entity telemetry contributor. */
        public static boolean unregisterBlockContributor(BlockTelemetryContributor contributor) {
            return contributor != null && BLOCK_CONTRIBUTORS.remove(contributor);
        }

        /** Collects all custom telemetry lines from {@link TreraTelemetryProvider} and external contributors. */
        public static void collectBlockTelemetry(ServerLevel level, BlockEntity be, List<Component> out) {
            if (level == null || be == null || out == null) {
                return;
            }
            if (be instanceof TreraTelemetryProvider provider) {
                provider.appendTreraTelemetry(level, out);
            }
            for (BlockTelemetryContributor contributor : BLOCK_CONTRIBUTORS) {
                contributor.append(level, be, out);
            }
        }

        /** Clears all registered contributors (for test isolation). */
        public static void clear() {
            BLOCK_CONTRIBUTORS.clear();
        }
    }
}
