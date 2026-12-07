package com.transitera.trera.world;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.core.AirspaceRouter;
import com.transitera.trera.core.WaterGrid;
import com.transitera.trera.platform.TreraNative;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * Minecraft {@link ServerLevel} implementation of {@link WaterGrid} supporting both fast
 * loaded-chunk-only queries (for per-tick traffic checks) and bounded on-demand chunk probing
 * (for cross-chunk water route verification without permanently force-loading intermediate chunks).
 */
public final class LevelWaterGrid implements WaterGrid {

    /** Default maximum number of unloaded chunks probed during a single water pathfind. */
    public static final int DEFAULT_MAX_PROBED_CHUNKS = 256;

    private final ServerLevel level;
    private final String dimensionId;
    private final boolean allowProbing;
    private final int maxProbedChunks;
    private final int minY;
    private final int maxY;
    private final Map<Long, ChunkAccess> chunkCache = new HashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private int probedUnloadedChunks = 0;

    private LevelWaterGrid(ServerLevel level, boolean allowProbing, int maxProbedChunks) {
        this.level = level;
        this.dimensionId = TreraNative.dimensionId(level);
        this.allowProbing = allowProbing;
        this.maxProbedChunks = maxProbedChunks;
        this.minY = TreraNative.minBuildY(level);
        this.maxY = TreraNative.maxBuildY(level);
    }

    /** Creates a non-probing grid that only inspects already-loaded chunks. */
    public static LevelWaterGrid loadedOnly(ServerLevel level) {
        return new LevelWaterGrid(level, false, 0);
    }

    /** Creates a grid that probes up to {@value #DEFAULT_MAX_PROBED_CHUNKS} unloaded chunks on demand. */
    public static LevelWaterGrid probing(ServerLevel level) {
        return new LevelWaterGrid(level, true, DEFAULT_MAX_PROBED_CHUNKS);
    }

    /** Creates a grid with a custom unloaded-chunk probe budget. */
    public static LevelWaterGrid probing(ServerLevel level, int maxProbedChunks) {
        return new LevelWaterGrid(level, true, Math.max(0, maxProbedChunks));
    }

    /**
     * Returns an {@link AirspaceRouter.HeightSampler} backed by loaded chunk heightmaps,
     * respecting ceilinged dimensions (such as the Nether) and returning
     * {@link AirspaceRouter#UNLOADED_COLUMN} for unloaded chunks.
     */
    public static AirspaceRouter.HeightSampler heightSampler(ServerLevel level) {
        boolean hasCeiling = level.dimensionType().hasCeiling();
        int minY = TreraNative.minBuildY(level);
        int maxY = TreraNative.maxBuildY(level);
        int ceilingY = hasCeiling ? Math.min(124, maxY - 4) : Integer.MAX_VALUE;
        return new AirspaceRouter.HeightSampler() {
            private final BlockPos.MutableBlockPos scanCursor = new BlockPos.MutableBlockPos();

            @Override
            public int highestSolidY(int x, int z) {
                ChunkAccess chunk = TreraNative.getLoadedChunk(level, x >> 4, z >> 4);
                if (chunk == null) {
                    return AirspaceRouter.UNLOADED_COLUMN;
                }
                if (!hasCeiling) {
                    return chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
                }
                // In ceilinged dimensions (Nether), scan down below bedrock roof to find open cavern floor
                boolean foundAir = false;
                for (int y = ceilingY - 1; y >= minY; y--) {
                    scanCursor.set(x, y, z);
                    BlockState state = TreraNative.getBlockStateFromChunk(chunk, scanCursor);
                    boolean solid = !state.getCollisionShape(chunk, scanCursor).isEmpty();
                    if (!solid) {
                        foundAir = true;
                    } else if (foundAir) {
                        return y;
                    }
                }
                return minY;
            }

            @Override
            public int ceilingY() {
                return ceilingY;
            }
        };
    }

    @Override
    public boolean isNavigableWater(int x, int y, int z) {
        ChunkAccess chunk = chunkAt(x, y, z);
        if (chunk == null) {
            return false;
        }
        cursor.set(x, y, z);
        BlockState state = TreraNative.getBlockStateFromChunk(chunk, cursor);
        FluidState fluidState = state.getFluidState();
        if (fluidState.isEmpty() || !state.getCollisionShape(chunk, cursor).isEmpty()) {
            return false;
        }
        if (fluidState.is(FluidTags.WATER)) {
            return true;
        }
        if (!TransiteraApi.config().allowCustomFluidWaterways()) {
            return false;
        }
        String fluidId = TreraNative.fluidId(fluidState);
        return TransiteraApi.navigableFluids().isNavigable(
                fluidId,
                VehicleSpecRegistry.ELECTRIC_CARGO_BOAT_ID,
                dimensionId,
                (id, tagId) -> TreraNative.fluidHasTag(fluidState, tagId)
        );
    }

    @Override
    public boolean isPassableHeadroom(int x, int y, int z) {
        if (y >= maxY) {
            return true;
        }
        ChunkAccess chunk = chunkAt(x, y, z);
        if (chunk == null) {
            return false;
        }
        cursor.set(x, y, z);
        BlockState state = TreraNative.getBlockStateFromChunk(chunk, cursor);
        FluidState fluidState = state.getFluidState();
        if (fluidState.is(FluidTags.WATER) || fluidState.is(FluidTags.LAVA)) {
            return false;
        }
        if (!fluidState.isEmpty() && TransiteraApi.config().allowCustomFluidWaterways()) {
            String fluidId = TreraNative.fluidId(fluidState);
            if (TransiteraApi.navigableFluids().isNavigable(
                    fluidId,
                    VehicleSpecRegistry.ELECTRIC_CARGO_BOAT_ID,
                    dimensionId,
                    (id, tagId) -> TreraNative.fluidHasTag(fluidState, tagId)
            )) {
                return false;
            }
        }
        return state.getCollisionShape(chunk, cursor).isEmpty();
    }

    private ChunkAccess chunkAt(int x, int y, int z) {
        if (y < minY || y >= maxY) {
            return null;
        }
        int cx = x >> 4;
        int cz = z >> 4;
        long key = (((long) cx) & 0xFFFFFFFFL) | ((((long) cz) & 0xFFFFFFFFL) << 32);
        if (chunkCache.containsKey(key)) {
            return chunkCache.get(key);
        }
        ChunkAccess chunk = TreraNative.getLoadedChunk(level, cx, cz);
        if (chunk == null && allowProbing && probedUnloadedChunks < maxProbedChunks) {
            chunk = TreraNative.loadChunkForProbe(level, cx, cz);
            probedUnloadedChunks++;
        }
        chunkCache.put(key, chunk);
        return chunk;
    }
}
