package com.transitera.trera.compat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Open HUD telemetry SPI allowing third-party addons to append custom lines to Transitera
 * Smart Port, Cargo Station, Communication Base Station, and vehicle tooltips across Jade,
 * WTHIT, and The One Probe.
 */
public interface TreraTelemetryProvider {

    /** Unique normalized provider identifier (e.g. {@code "myaddon:freight_eta"}). */
    String providerId();

    /** Ordering priority (lower values execute earlier). Defaults to {@code 100}. */
    default int priority() {
        return 100;
    }

    /** Appends custom telemetry lines for a Transitera block entity on the server. */
    default void appendBlockTelemetry(
            ServerLevel level,
            BlockPos pos,
            BlockEntity blockEntity,
            List<Component> lines
    ) {
    }

    /** Appends custom telemetry lines for a Transitera vehicle entity on the server. */
    default void appendEntityTelemetry(
            ServerLevel level,
            Entity entity,
            List<Component> lines
    ) {
    }

    /** Thread-safe global registry of {@link TreraTelemetryProvider} contributors. */
    final class Registry {

        private static final Logger LOGGER = LoggerFactory.getLogger(TreraTelemetryProvider.class);
        private static final Comparator<TreraTelemetryProvider> ORDER = Comparator
                .comparingInt(TreraTelemetryProvider::priority)
                .thenComparing(p -> normalize(p.providerId()));
        private static final List<TreraTelemetryProvider> PROVIDERS = new CopyOnWriteArrayList<>();

        private Registry() {
        }

        /** Registers or replaces a telemetry provider keyed by normalized {@code providerId()}. */
        public static synchronized void register(TreraTelemetryProvider provider) {
            Objects.requireNonNull(provider, "provider");
            String id = normalize(provider.providerId());
            if (id.isEmpty()) {
                throw new IllegalArgumentException("providerId must not be blank");
            }
            List<TreraTelemetryProvider> updated = new ArrayList<>(PROVIDERS);
            updated.removeIf(existing -> normalize(existing.providerId()).equals(id));
            updated.add(provider);
            updated.sort(ORDER);
            PROVIDERS.clear();
            PROVIDERS.addAll(updated);
        }

        /** Unregisters a telemetry provider by ID. */
        public static synchronized boolean unregister(String providerId) {
            String id = normalize(providerId);
            if (id.isEmpty()) {
                return false;
            }
            return PROVIDERS.removeIf(existing -> normalize(existing.providerId()).equals(id));
        }

        /** Returns an unmodifiable snapshot of registered providers in priority order. */
        public static List<TreraTelemetryProvider> all() {
            return Collections.unmodifiableList(new ArrayList<>(PROVIDERS));
        }

        /** Removes all registered providers (for test isolation). */
        public static synchronized void clear() {
            PROVIDERS.clear();
        }

        /** Collects additional block telemetry lines from all registered providers safely. */
        public static List<Component> collectBlockLines(
                ServerLevel level,
                BlockPos pos,
                BlockEntity blockEntity
        ) {
            if (PROVIDERS.isEmpty() || level == null || pos == null || blockEntity == null) {
                return List.of();
            }
            List<Component> lines = new ArrayList<>();
            for (TreraTelemetryProvider provider : PROVIDERS) {
                try {
                    provider.appendBlockTelemetry(level, pos, blockEntity, lines);
                } catch (Throwable ex) {
                    LOGGER.warn(
                            "Transitera telemetry provider '{}' failed on block {}: {}",
                            provider.providerId(),
                            pos,
                            ex.toString()
                    );
                }
            }
            return lines;
        }

        /** Collects additional entity telemetry lines from all registered providers safely. */
        public static List<Component> collectEntityLines(ServerLevel level, Entity entity) {
            if (PROVIDERS.isEmpty() || level == null || entity == null) {
                return List.of();
            }
            List<Component> lines = new ArrayList<>();
            for (TreraTelemetryProvider provider : PROVIDERS) {
                try {
                    provider.appendEntityTelemetry(level, entity, lines);
                } catch (Throwable ex) {
                    LOGGER.warn(
                            "Transitera telemetry provider '{}' failed on entity {}: {}",
                            provider.providerId(),
                            entity.getId(),
                            ex.toString()
                    );
                }
            }
            return lines;
        }

        private static String normalize(String raw) {
            return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        }
    }
}
