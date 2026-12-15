package com.transitera.trera.world;

import net.minecraft.network.chat.Component;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DroneFlight;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VirtualTransitEngine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Server-side station addresses and rift visuals shared by the five platforms. */
public final class DroneLinks {
    private DroneLinks() {
    }

    /** Localized names for built-in worlds, full resource IDs for custom dimensions. */
    public static String dimensionLabel(String dimension) {
        if (dimension.isEmpty()) {
            return "";
        }
        String name = switch (dimension) {
            case "minecraft:overworld", "minecraft:the_nether", "minecraft:the_end" ->
                    Component.translatable("gui.trera.dimension." + dimension.substring(10)).getString();
            default -> dimension;
        };
        return "[" + name + "] ";
    }

    /** An empty dimension denotes the local dimension, including legacy coordinate-only targets. */
    public record Target(String dimension, StationEntry entry) {
        public BlockPos pos() {
            BlockPos3i p = entry.pos();
            return new BlockPos(p.x(), p.y(), p.z());
        }

        public int distance(BlockPos3i origin) {
            return dimension.isEmpty() ? origin.manhattanDistance(entry.pos()) : -1;
        }
    }

    /** Uses persistent station registries only. No remote chunks are requested. */
    public static List<Target> targets(ServerLevel level, BlockPos3i self, StationType type, boolean rift,
                                       Function<ServerLevel, StationRegistry> registries) {
        List<Target> result = new ArrayList<>();
        for (StationEntry entry : registries.apply(level).listCompatibleTargets(self, type)) {
            result.add(new Target("", entry));
        }
        if (type == StationType.CARGO_STATION && rift) {
            int localCount = result.size();
            for (ServerLevel other : level.getServer().getAllLevels()) {
                if (other == level) {
                    continue;
                }
                StationRegistry remote = registries.apply(other);
                for (StationEntry entry : remote.snapshot()) {
                    if (entry.type() == StationType.CARGO_STATION) {
                        result.add(new Target(remote.dimensionId(), entry));
                    }
                }
            }
            result.subList(localCount, result.size()).sort(Comparator.comparing(Target::dimension)
                    .thenComparing(t -> t.entry().pos()));
        }
        return result;
    }

    /** Keep the selected address inside the packet limit without truncating server-side cycling. */
    public static List<Target> forSync(List<Target> targets, BlockPos pos, String dimension) {
        if (targets.size() <= 256) {
            return targets;
        }
        List<Target> page = new ArrayList<>(targets.subList(0, 256));
        for (int i = 256; i < targets.size(); i++) {
            Target candidate = targets.get(i);
            if (candidate.dimension().equals(dimension) && candidate.pos().equals(pos)) {
                page.set(255, candidate);
                break;
            }
        }
        return page;
    }

    /** Both coordinates and dimension identify the selected station. */
    public static Target cycle(List<Target> targets, BlockPos selected, String dimension, int delta) {
        if (targets.isEmpty()) {
            return null;
        }
        for (int i = 0; i < targets.size(); i++) {
            Target t = targets.get(i);
            if (t.dimension().equals(dimension) && t.pos().equals(selected)) {
                return targets.get(Math.floorMod(i + delta, targets.size()));
            }
        }
        return targets.get(delta < 0 ? targets.size() - 1 : 0);
    }

    /** Never silently redirect a missing dimension to the current level. */
    public static ServerLevel resolve(ServerLevel level, String dimension, Function<ServerLevel, StationRegistry> registries) {
        if (dimension.isEmpty()) {
            return level;
        }
        for (ServerLevel other : level.getServer().getAllLevels()) {
            if (registries.apply(other).dimensionId().equals(dimension)) {
                return other;
            }
        }
        return null;
    }

    /** During ascent the visible entity is at the source, but its flight is saved at the destination. */
    public static ServerLevel owner(ServerLevel visible, UUID id, Function<ServerLevel, VirtualTransitEngine> engines) {
        TransitRecord local = engines.apply(visible).getTransit(id).orElse(null);
        if (local != null && !local.isRiftAscent()) {
            return visible;
        }
        String dimension = engines.apply(visible).stationRegistry().dimensionId();
        for (ServerLevel level : visible.getServer().getAllLevels()) {
            if (level != visible && engines.apply(level).getTransit(id)
                    .filter(t -> t.isRiftAscent() && dimension.equals(t.riftDeparture())).isPresent()) {
                return level;
            }
        }
        return null;
    }

    /** Two violet arcs converge on the hovering drone in the last twelve ticks before transfer. */
    public static void charge(ServerLevel source, TransitRecord flight) {
        int tick = (int) Math.round(flight.segmentProgress() * DroneFlight.RIFT_TICKS);
        int start = DroneFlight.RIFT_TICKS - DroneFlight.HOVER_TICKS;
        if (tick < start) {
            return;
        }
        Vec3d center = flight.currentPos();
        double t = (double) (tick - start) / DroneFlight.HOVER_TICKS;
        double radius = 1.1 - 0.75 * t;
        double x = radius * Math.cos(t * Math.PI);
        double z = radius * Math.sin(t * Math.PI);
        for (int side = -1; side <= 1; side += 2) {
            source.sendParticles(ParticleTypes.REVERSE_PORTAL, center.x() + side * x,
                    center.y() + 0.3, center.z() + side * z, 3, 0.04, 0.05, 0.04, 0.015);
        }
    }

    /** Mark either end of a crossing without creating a chunk ticket. */
    public static void flash(ServerLevel level, Vec3d center) {
        if (level == null || !level.hasChunk(center.chunkX(), center.chunkZ())) {
            return;
        }
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, center.x(), center.y() + 0.25, center.z(),
                28, 0.46, 0.07, 0.46, 0.045);
        level.sendParticles(ParticleTypes.END_ROD, center.x(), center.y() + 0.25, center.z(),
                8, 0.25, 0.05, 0.25, 0.025);
    }

    /** Drone modules are limited to one stack per station, even when split across slots. */
    public static boolean canInstall(Container inventory, int start, int slot, ItemStack stack, String id, boolean cargo) {
        if (!UpgradeSummary.isDroneUpgrade(id)) {
            return true;
        }
        if (!cargo) {
            return false;
        }
        for (int i = start; i < start + LogisticsConstants.MACHINE_UPGRADE_SLOTS; i++) {
            if (i != slot && inventory.getItem(i).is(stack.getItem())) {
                return false;
            }
        }
        return true;
    }
}
