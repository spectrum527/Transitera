package com.transitera.trera.world;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitPhase;
import com.transitera.trera.core.TransitSnapshot;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import com.transitera.trera.core.WaterRouteKey;
import com.transitera.trera.platform.TreraNbt;
import com.transitera.trera.platform.TreraSavedDataBase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Per-dimension persistent storage for Transitera stations, active virtual transits, serialized
 * cargo holds for in-transit vehicles, and cached verified water routes.
 */
public final class LogisticsSavedData extends TreraSavedDataBase {

    private static final Logger LOGGER = LoggerFactory.getLogger(LogisticsSavedData.class);
    private static final int MAX_CACHED_ROUTES = 512;

    private final Set<String> dispatchedOrders = new LinkedHashSet<>();

    /** Reserve the key before invoking dispatch so callbacks cannot re-enter the same order. */
    synchronized com.transitera.trera.api.network.NetworkDispatchOutcome dispatchOnce(
            String orderId, java.util.function.Supplier<com.transitera.trera.api.network.NetworkDispatchOutcome> dispatch) {
        if (!dispatchedOrders.add(orderId)) {
            return com.transitera.trera.api.network.NetworkDispatchOutcome.fail(
                    com.transitera.trera.core.DispatchFailure.NO_VEHICLE,
                    "status.trera.failure.duplicate_order", "Shipment already dispatched");
        }
        boolean accepted = false;
        try {
            var result = dispatch.get();
            accepted = result.success();
            return result;
        } finally {
            if (accepted) {
                setDirty();
            } else {
                dispatchedOrders.remove(orderId);
            }
        }
    }

    private final StationRegistry stationRegistry;
    private final VirtualTransitEngine engine;
    private final Map<UUID, List<ItemStack>> transitCargos = new LinkedHashMap<>();
    // Preserve the original item components when an addon codec is missing.
    private final Map<UUID, CompoundTag> unavailableCargo = new LinkedHashMap<>();

    /** A partially decoded shipment must not be delivered, cancelled or overwritten. */
    public boolean cargoAvailable(UUID id) {
        return !unavailableCargo.containsKey(id);
    }
    private final Map<WaterRouteKey, List<Vec3d>> cachedWaterRoutes = new LinkedHashMap<>();
    private final Set<BlockPos3i> chunkLoadedStations = new LinkedHashSet<>();

    /** Creates a new empty SavedData container for the given dimension ID. */
    public LogisticsSavedData(String dimensionId) {
        this.stationRegistry = new StationRegistry(dimensionId);
        this.engine = new VirtualTransitEngine(this.stationRegistry);
    }

    /** Returns the dimension-scoped station registry. */
    public StationRegistry stationRegistry() {
        return stationRegistry;
    }

    /** Returns the dimension-scoped virtual transit simulation engine. */
    public VirtualTransitEngine engine() {
        return engine;
    }

    /** Stores a deep copy of the cargo stacks belonging to {@code transitId}. */
    public void setCargo(UUID transitId, List<ItemStack> items) {
        List<ItemStack> copy = new ArrayList<>(items.size());
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                copy.add(stack.copy());
            }
        }
        transitCargos.put(transitId, copy);
        setDirty();
    }

    /** Returns the mutable list of cargo stacks for {@code transitId} (never null). */
    public List<ItemStack> getCargo(UUID transitId) {
        return transitCargos.computeIfAbsent(transitId, ignored -> new ArrayList<>());
    }

    /** Removes stored cargo for a completed or cancelled transit. */
    public List<ItemStack> removeCargo(UUID transitId) {
        List<ItemStack> removed = transitCargos.remove(transitId);
        if (removed != null) {
            setDirty();
            return removed;
        }
        return Collections.emptyList();
    }

    /** Looks up a cached water waypoint list between two water berth blocks. */
    public List<Vec3d> getCachedWaterRoute(BlockPos3i originBerth, BlockPos3i targetBerth) {
        if (originBerth == null || targetBerth == null) {
            return null;
        }
        List<Vec3d> direct = cachedWaterRoutes.get(new WaterRouteKey(originBerth, targetBerth));
        if (direct != null && !direct.isEmpty()) {
            return direct;
        }
        List<Vec3d> reverse = cachedWaterRoutes.get(new WaterRouteKey(targetBerth, originBerth));
        if (reverse != null && !reverse.isEmpty()) {
            List<Vec3d> flipped = new ArrayList<>(reverse);
            Collections.reverse(flipped);
            return List.copyOf(flipped);
        }
        return null;
    }

    /** Caches a verified water waypoint path between two berths. */
    public void cacheWaterRoute(BlockPos3i originBerth, BlockPos3i targetBerth, List<Vec3d> waypoints) {
        if (originBerth == null || targetBerth == null || waypoints == null || waypoints.isEmpty()) {
            return;
        }
        WaterRouteKey key = new WaterRouteKey(originBerth, targetBerth);
        if (!cachedWaterRoutes.containsKey(key) && cachedWaterRoutes.size() >= MAX_CACHED_ROUTES) {
            WaterRouteKey oldest = cachedWaterRoutes.keySet().iterator().next();
            cachedWaterRoutes.remove(oldest);
        }
        cachedWaterRoutes.put(key, List.copyOf(waypoints));
        setDirty();
    }

    /** Invalidates cached water routes referencing {@code berthPos}. */
    public void invalidateWaterRoutesFor(BlockPos3i berthPos) {
        if (berthPos == null || cachedWaterRoutes.isEmpty()) {
            return;
        }
        boolean changed = cachedWaterRoutes.keySet().removeIf(key -> key.touches(berthPos));
        if (changed) {
            setDirty();
        }
    }

    /** Invalidates a specific cached water route between two berths. */
    public void invalidateWaterRoute(BlockPos3i a, BlockPos3i b) {
        if (a == null || b == null) {
            return;
        }
        boolean removed = cachedWaterRoutes.remove(new WaterRouteKey(a, b)) != null;
        removed |= cachedWaterRoutes.remove(new WaterRouteKey(b, a)) != null;
        if (removed) {
            setDirty();
        }
    }

    /** Records or clears whether the station at {@code pos} should hold chunk-loading tickets across restarts. */
    public void setChunkLoaderStation(BlockPos3i pos, boolean active) {
        if (pos == null) {
            return;
        }
        boolean changed = active ? chunkLoadedStations.add(pos) : chunkLoadedStations.remove(pos);
        if (changed) {
            setDirty();
        }
    }

    /** Returns an immutable snapshot of stations persisted with active chunk-loading upgrades. */
    public Set<BlockPos3i> getChunkLoadedStations() {
        return Set.copyOf(chunkLoadedStations);
    }

    /** Converts a Minecraft BlockPos to a pure-core BlockPos3i. */
    public static BlockPos3i toPos3i(BlockPos pos) {
        return new BlockPos3i(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Converts a pure-core BlockPos3i to a Minecraft BlockPos. */
    public static BlockPos toBlockPos(BlockPos3i pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    @Override
    public CompoundTag saveToTag(HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        ListTag orders = new ListTag();
        for (String id : dispatchedOrders) {
            CompoundTag record = new CompoundTag();
            record.putString("id", id);
            orders.add(record);
        }
        root.put("dispatched_orders", orders);

        // 1. Stations
        ListTag stationList = new ListTag();
        for (StationEntry entry : stationRegistry.snapshot()) {
            CompoundTag st = new CompoundTag();
            writePos(st, "pos", entry.pos());
            st.putString("type", entry.type().name());
            st.putString("name", entry.customName());
            if (entry.waterBerthPos() != null) {
                writePos(st, "berth", entry.waterBerthPos());
            }
            st.putInt("maxBays", entry.maxDroneBays());
            st.putInt("docked", entry.dockedDrones());
            st.putInt("dockedMask", entry.dockedBayMask());
            st.putInt("reserved", entry.reservedInboundDrones());
            stationList.add(st);
        }
        root.put("stations", stationList);

        // 2. Active transits
        ListTag transitList = new ListTag();
        for (TransitSnapshot snap : engine.captureSnapshots()) {
            CompoundTag tr = new CompoundTag();
            tr.putString("id", snap.id().toString());
            tr.putString("kind", snap.vehicleKind().name());
            tr.putString("vehicleId", snap.vehicleId());
            if (!snap.vehicleTag().isEmpty()) {
                tr.put("vehicleStack", com.transitera.trera.world.DroneStacks.stored(snap.vehicleTag()));
            }
            writePos(tr, "origin", snap.originPos());
            writePos(tr, "target", snap.targetPos());
            tr.putInt("originBay", snap.originBay());
            tr.putInt("targetBay", snap.targetBay());
            tr.putBoolean("autoReturn", snap.autoReturn());
            tr.putBoolean("returnPrepaid", snap.returnPrepaid());
            tr.put("waypoints", writeWaypoints(snap.waypoints()));
            tr.putInt("wpIdx", snap.waypointIndex());
            tr.putDouble("segProg", snap.segmentProgress());
            writeVec(tr, "nom", snap.nominalPos());
            writeVec(tr, "cur", snap.currentPos());
            tr.putFloat("yaw", snap.yaw());
            tr.putDouble("speed", snap.baseSpeed());
            tr.putString("phase", snap.phase().name());
            tr.putBoolean("hasRider", snap.hasRider());
            tr.putBoolean("physLoaded", snap.physicalEntityLoaded());
            tr.putInt("ticksWait", snap.ticksWaiting());
            tr.putDouble("vertAvoid", snap.verticalAvoidanceOffset());
            tr.putDouble("latStarboard", snap.lateralStarboardOffset());
            tr.putInt("laneSlot", snap.laneSlot());
            tr.putInt("maxObsY", snap.maxObstacleY());
            tr.putInt("entityGen", snap.entityGeneration());
            if (!snap.riftDeparture().isEmpty()) {
                tr.putString("riftDeparture", snap.riftDeparture());
            }
            transitList.add(tr);
        }
        root.put("transits", transitList);

        // 3. Serialized cargo holds per transit UUID
        ListTag cargoList = new ListTag();
        for (Map.Entry<UUID, List<ItemStack>> entry : transitCargos.entrySet()) {
            if (!cargoAvailable(entry.getKey()) || engine.getTransit(entry.getKey()).isEmpty()) {
                continue;
            }
            CompoundTag ct = new CompoundTag();
            ct.putString("id", entry.getKey().toString());
            TreraNbt.saveItemList(ct, "items", entry.getValue(), registries);
            cargoList.add(ct);
        }
        unavailableCargo.forEach((id, raw) -> {
            if (engine.getTransit(id).isPresent()) cargoList.add(raw.copy());
        });
        root.put("cargos", cargoList);

        // 4. Cached water routes (typed WaterRouteKey)
        ListTag routeList = new ListTag();
        for (Map.Entry<WaterRouteKey, List<Vec3d>> entry : cachedWaterRoutes.entrySet()) {
            CompoundTag rt = new CompoundTag();
            writePos(rt, "originBerth", entry.getKey().originBerth());
            writePos(rt, "targetBerth", entry.getKey().targetBerth());
            rt.put("waypoints", writeWaypoints(entry.getValue()));
            routeList.add(rt);
        }
        root.put("waterRoutes", routeList);

        // 5. Persisted chunk-loaded stations
        ListTag chunkLoaderList = new ListTag();
        for (BlockPos3i pos : chunkLoadedStations) {
            CompoundTag cl = new CompoundTag();
            writePos(cl, "pos", pos);
            chunkLoaderList.add(cl);
        }
        root.put("chunkLoaders", chunkLoaderList);

        return root;
    }

    /** Restores a {@link LogisticsSavedData} instance from NBT. */
    public static LogisticsSavedData loadFromTag(
            CompoundTag root,
            HolderLookup.Provider registries,
            String dimensionId
    ) {
        LogisticsSavedData data = new LogisticsSavedData(dimensionId);
        for (CompoundTag record : TreraNbt.getCompoundList(root, "dispatched_orders")) {
            String id = TreraNbt.getString(record, "id", "");
            if (!id.isBlank()) {
                data.dispatchedOrders.add(id);
            }
        }

        // 1. Stations
        List<StationEntry> stations = new ArrayList<>();
        for (CompoundTag st : TreraNbt.getCompoundList(root, "stations")) {
            try {
                BlockPos3i pos = readPos(st, "pos");
                StationType type = StationType.valueOf(TreraNbt.getString(st, "type", StationType.SMART_PORT.name()));
                String name = TreraNbt.getString(st, "name", "");
                BlockPos3i berth = st.contains("berth") ? readPos(st, "berth") : null;
                int maxBays = TreraNbt.getInt(st, "maxBays", type.maxDroneBays());
                int docked = TreraNbt.getInt(st, "docked", 0);
                int dockedMask = st.contains("dockedMask") ? TreraNbt.getInt(st, "dockedMask", -1) : -1;
                int reserved = TreraNbt.getInt(st, "reserved", 0);
                stations.add(new StationEntry(pos, type, name, berth, maxBays, docked, reserved, dockedMask));
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping malformed Transitera station entry during load: {}", ex.getMessage());
            }
        }
        data.stationRegistry.loadSnapshot(stations);

        // 2. Active transits
        List<TransitSnapshot> snapshots = new ArrayList<>();
        for (CompoundTag tr : TreraNbt.getCompoundList(root, "transits")) {
            try {
                UUID id = UUID.fromString(TreraNbt.getString(tr, "id", ""));
                VehicleKind kind = VehicleKind.valueOf(TreraNbt.getString(tr, "kind", VehicleKind.ELECTRIC_CARGO_BOAT.name()));
                BlockPos3i origin = readPos(tr, "origin");
                BlockPos3i target = readPos(tr, "target");
                int originBay = TreraNbt.getInt(tr, "originBay", -1);
                int targetBay = TreraNbt.getInt(tr, "targetBay", -1);
                boolean autoReturn = TreraNbt.getBoolean(tr, "autoReturn", false);
                boolean returnPrepaid = TreraNbt.getBoolean(tr, "returnPrepaid", false);
                List<Vec3d> waypoints = readWaypoints(tr, "waypoints");
                int wpIdx = TreraNbt.getInt(tr, "wpIdx", 0);
                double segProg = TreraNbt.getDouble(tr, "segProg", 0.0);
                Vec3d nom = readVec(tr, "nom");
                Vec3d cur = readVec(tr, "cur");
                float yaw = TreraNbt.getFloat(tr, "yaw", 0.0f);
                double speed = Math.max(0.05, TreraNbt.getDouble(tr, "speed", kind.baseSpeed()));
                TransitPhase phase = TransitPhase.valueOf(TreraNbt.getString(tr, "phase", TransitPhase.EN_ROUTE_OUTBOUND.name()));
                boolean hasRider = TreraNbt.getBoolean(tr, "hasRider", false);
                int ticksWait = TreraNbt.getInt(tr, "ticksWait", 0);
                double vertAvoid = TreraNbt.getDouble(tr, "vertAvoid", 0.0);
                double latStarboard = TreraNbt.getDouble(tr, "latStarboard", 0.0);
                int laneSlot = TreraNbt.getInt(tr, "laneSlot", 0);
                int maxObsY = TreraNbt.getInt(tr, "maxObsY", 0);
                int entityGen = Math.max(0, TreraNbt.getInt(tr, "entityGen", 0));
                // Reset physicalEntityLoaded to false on restart so LogisticsLevelManager cleanly rebinds or materializes
                snapshots.add(new TransitSnapshot(
                        id, kind, origin, target, originBay, targetBay, autoReturn, returnPrepaid,
                        waypoints, wpIdx, segProg, nom, cur, yaw, speed, phase, hasRider,
                        false, ticksWait, vertAvoid, latStarboard, laneSlot, maxObsY, entityGen,
                        TreraNbt.getString(tr, "riftDeparture", ""), TreraNbt.getString(tr, "vehicleId", ""),
                        tr.contains("vehicleStack") ? TreraNbt.getCompound(tr, "vehicleStack").toString() : ""
                ));
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping malformed Transitera transit snapshot during load: {}", ex.getMessage());
            }
        }
        data.engine.loadSnapshots(snapshots);

        // 3. Cargo holds
        for (CompoundTag ct : TreraNbt.getCompoundList(root, "cargos")) {
            try {
                UUID id = UUID.fromString(TreraNbt.getString(ct, "id", ""));
                if (ct.contains("items") && data.engine.getTransit(id).filter(
                        flight -> flight.vehicleKind().isDrone()).isPresent()) {
                    data.unavailableCargo.put(id, ct.copy());
                    var ops = net.minecraft.resources.RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE, registries);
                    var decoded = ItemStack.CODEC.listOf().parse(ops, ct.get("items")).result();
                    if (decoded.isPresent()) {
                        data.transitCargos.put(id, new ArrayList<>(decoded.get()));
                        data.unavailableCargo.remove(id);
                    } else {
                        LOGGER.warn("Holding shipment {} until all its item components can be loaded", id);
                    }
                } else {
                    data.transitCargos.put(id, TreraNbt.loadItemList(ct, "items", registries));
                }
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping malformed Transitera transit cargo during load: {}", ex.getMessage());
            }
        }

        // 4. Cached water routes (supports both typed WaterRouteKey and legacy string key migration)
        for (CompoundTag rt : TreraNbt.getCompoundList(root, "waterRoutes")) {
            List<Vec3d> waypoints = readWaypoints(rt, "waypoints");
            if (waypoints.isEmpty()) {
                continue;
            }
            if (rt.contains("originBerth") && rt.contains("targetBerth")) {
                WaterRouteKey key = new WaterRouteKey(readPos(rt, "originBerth"), readPos(rt, "targetBerth"));
                data.cachedWaterRoutes.put(key, List.copyOf(waypoints));
            } else {
                String legacyKey = TreraNbt.getString(rt, "key", "");
                WaterRouteKey parsed = parseLegacyRouteKey(legacyKey);
                if (parsed != null) {
                    data.cachedWaterRoutes.put(parsed, List.copyOf(waypoints));
                }
            }
        }

        // 5. Persisted chunk-loaded stations
        for (CompoundTag cl : TreraNbt.getCompoundList(root, "chunkLoaders")) {
            if (cl.contains("pos")) {
                data.chunkLoadedStations.add(readPos(cl, "pos"));
            }
        }

        return data;
    }

    private static WaterRouteKey parseLegacyRouteKey(String legacyKey) {
        if (legacyKey == null || !legacyKey.contains("->")) {
            return null;
        }
        String[] halves = legacyKey.split("->", 2);
        BlockPos3i a = parsePosToken(halves[0]);
        BlockPos3i b = parsePosToken(halves[1]);
        return (a != null && b != null) ? new WaterRouteKey(a, b) : null;
    }

    private static BlockPos3i parsePosToken(String token) {
        if (token == null) {
            return null;
        }
        String[] parts = token.split(",");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new BlockPos3i(
                    Integer.parseInt(parts[0].trim()),
                    Integer.parseInt(parts[1].trim()),
                    Integer.parseInt(parts[2].trim())
            );
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static void writePos(CompoundTag parent, String key, BlockPos3i pos) {
        CompoundTag p = new CompoundTag();
        p.putInt("x", pos.x());
        p.putInt("y", pos.y());
        p.putInt("z", pos.z());
        parent.put(key, p);
    }

    private static BlockPos3i readPos(CompoundTag parent, String key) {
        CompoundTag p = TreraNbt.getCompound(parent, key);
        return new BlockPos3i(
                TreraNbt.getInt(p, "x", 0),
                TreraNbt.getInt(p, "y", 0),
                TreraNbt.getInt(p, "z", 0)
        );
    }

    private static void writeVec(CompoundTag parent, String key, Vec3d vec) {
        CompoundTag v = new CompoundTag();
        v.putDouble("x", vec.x());
        v.putDouble("y", vec.y());
        v.putDouble("z", vec.z());
        parent.put(key, v);
    }

    private static Vec3d readVec(CompoundTag parent, String key) {
        CompoundTag v = TreraNbt.getCompound(parent, key);
        return new Vec3d(
                TreraNbt.getDouble(v, "x", 0.0),
                TreraNbt.getDouble(v, "y", 0.0),
                TreraNbt.getDouble(v, "z", 0.0)
        );
    }

    private static ListTag writeWaypoints(List<Vec3d> waypoints) {
        ListTag list = new ListTag();
        for (Vec3d wp : waypoints) {
            CompoundTag v = new CompoundTag();
            v.putDouble("x", wp.x());
            v.putDouble("y", wp.y());
            v.putDouble("z", wp.z());
            list.add(v);
        }
        return list;
    }

    private static List<Vec3d> readWaypoints(CompoundTag parent, String key) {
        List<CompoundTag> tags = TreraNbt.getCompoundList(parent, key);
        List<Vec3d> result = new ArrayList<>(tags.size());
        for (CompoundTag v : tags) {
            result.add(new Vec3d(
                    TreraNbt.getDouble(v, "x", 0.0),
                    TreraNbt.getDouble(v, "y", 0.0),
                    TreraNbt.getDouble(v, "z", 0.0)
            ));
        }
        return result;
    }
}
