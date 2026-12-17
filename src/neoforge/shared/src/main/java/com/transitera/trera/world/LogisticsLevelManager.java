package com.transitera.trera.world;

import com.transitera.trera.TreraRegistries;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.event.TransitCancelEvent;
import com.transitera.trera.api.network.LogisticsNetworkBackend;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.network.StationStatusView;
import com.transitera.trera.api.network.TransitStatusView;
import com.transitera.trera.block.TreraWrenchHelper;
import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.SmartPortBlockEntity;
import com.transitera.trera.core.AirspaceRouter;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.DroneFlight;
import com.transitera.trera.core.EnergyCost;
import com.transitera.trera.core.StationEntry;
import com.transitera.trera.core.StationRegistry;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TransitPhase;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.VirtualTransitEngine;
import com.transitera.trera.core.WaterGrid;
import com.transitera.trera.entity.CargoDroneEntity;
import com.transitera.trera.entity.ElectricCargoBoatEntity;
import com.transitera.trera.platform.LogisticsChunkTickets;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.world.DroneStacks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Server-side level coordinator driving {@link VirtualTransitEngine} every tick,
 * seamlessly materializing/syncing/dematerializing physical boats and drones across
 * loaded and unloaded chunks without losing cargo or rider state.
 */
public final class LogisticsLevelManager {

    private static final int BOOTSTRAP_CHUNK_LOADER_TTL_TICKS = 40;
    private static final Map<ServerLevel, Map<UUID, Entity>> LIVE_ENTITIES = new WeakHashMap<>();
    private static final Set<ServerLevel> BOOTSTRAPPED_LEVELS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Map<BlockPos3i, Integer>> BOOTSTRAP_LEASES = new WeakHashMap<>();

    private LogisticsLevelManager() {
    }

    /** Subscribes level tick, server/level lifecycle, network backend, and wrench listeners on the game bus. */
    public static void install(IEventBus gameBus) {
        gameBus.addListener(ServerAboutToStartEvent.class, event -> TransiteraApi.network().clearBackends());
        gameBus.addListener(ServerStartedEvent.class, event -> {
            for (ServerLevel serverLevel : event.getServer().getAllLevels()) {
                registerNetworkBackend(serverLevel);
            }
        });
        gameBus.addListener(ServerStoppedEvent.class, event -> {
            TransiteraApi.network().clearBackends();
            LIVE_ENTITIES.clear();
            BOOTSTRAPPED_LEVELS.clear();
            BOOTSTRAP_LEASES.clear();
        });
        gameBus.addListener(LevelEvent.Load.class, event -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                registerNetworkBackend(serverLevel);
            }
        });
        gameBus.addListener(LevelTickEvent.Post.class, event -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                AddonTerminals.tick(serverLevel);
                tickLevel(serverLevel);
            }
        });
        gameBus.addListener(LevelEvent.Unload.class, event -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                TransiteraApi.network().unregisterBackend(TreraNative.dimensionId(serverLevel));
                LIVE_ENTITIES.remove(serverLevel);
                BOOTSTRAPPED_LEVELS.remove(serverLevel);
                BOOTSTRAP_LEASES.remove(serverLevel);
                LogisticsChunkTickets.clearLevel(serverLevel);
            }
        });
        gameBus.addListener(
                EventPriority.LOW,
                false,
                PlayerInteractEvent.RightClickBlock.class,
                TreraWrenchHelper::onRightClickBlock
        );
    }

    /** Registers (or refreshes) the {@link LogisticsNetworkBackend} for {@code serverLevel}. */
    public static void registerNetworkBackend(ServerLevel serverLevel) {
        if (serverLevel == null) {
            return;
        }
        TransiteraApi.network().registerBackend(new ServerLevelNetworkBackend(serverLevel));
    }

    /** Returns the persistent {@link LogisticsSavedData} for {@code level}. */
    public static LogisticsSavedData getData(ServerLevel level) {
        return LogisticsSavedData.getOrCreate(level);
    }

    /** Associates a newly launched physical entity with its active transit UUID. */
    public static void bindLiveEntity(ServerLevel level, UUID transitId, Entity entity) {
        LIVE_ENTITIES.computeIfAbsent(level, ignored -> new HashMap<>()).put(transitId, entity);
    }

    /** Returns the currently materialized physical entity for {@code transitId}, if any. */
    public static Entity findLiveEntity(ServerLevel level, UUID transitId) {
        Map<UUID, Entity> map = LIVE_ENTITIES.get(level);
        if (map == null) {
            return null;
        }
        Entity entity = map.get(transitId);
        if (entity != null && entity.isRemoved()) {
            map.remove(transitId);
            return null;
        }
        return entity;
    }

    /** Returns the number of active (non-completed) transits in {@code level}. */
    public static int getActiveTransitCount(ServerLevel level) {
        return getData(level).engine().activeTransits().size();
    }

    /**
     * Cancels an active transit (e.g. if its physical entity was destroyed or its waiting station
     * was broken) and returns any cargo stacks still stored in {@link LogisticsSavedData}.
     */
    public static List<ItemStack> cancelAndTakeCargo(ServerLevel level, UUID transitId) {
        return cancelAndTakeCargo(level, transitId, TransitCancelEvent.CancelReason.DESTROYED);
    }

    /**
     * Cancels an active transit with an explicit {@link TransitCancelEvent.CancelReason} and returns
     * any cargo stacks still stored in {@link LogisticsSavedData}.
     */
    public static List<ItemStack> cancelAndTakeCargo(
            ServerLevel level,
            UUID transitId,
            TransitCancelEvent.CancelReason reason
    ) {
        LogisticsSavedData data = getData(level);
        Optional<TransitRecord> existing = data.engine().getTransit(transitId);
        if (!data.cargoAvailable(transitId)) return List.of();
        if (existing.isPresent()) {
            TransitRecord rec = existing.get();
            if (rec.vehicleKind().isDrone() && rec.phase() == TransitPhase.WAITING_RETURN_ENERGY) {
                BlockPos targetBlock = LogisticsSavedData.toBlockPos(rec.targetPos());
                if (level.hasChunkAt(targetBlock)
                        && level.getBlockEntity(targetBlock) instanceof CargoStationBlockEntity station) {
                    station.clearWaitingReturnBay(rec.id());
                }
            }
        }
        data.engine().cancelTransit(
                transitId,
                reason == null ? TransitCancelEvent.CancelReason.API : reason,
                ""
        );
        ServerLevel visible = existing.map(rec -> visibleLevel(level, rec)).orElse(level);
        Map<UUID, Entity> map = LIVE_ENTITIES.get(visible);
        if (map != null) {
            Entity removed = map.remove(transitId);
            if (removed instanceof CargoDroneEntity drone) {
                drone.setDematerializing(true);
                drone.discard();
            }
        }
        List<ItemStack> cargo = data.removeCargo(transitId);
        data.setDirty();
        return cargo;
    }

    private static ServerLevel departureLevel(ServerLevel level, String dimension) {
        return DroneLinks.resolve(level, dimension, other -> getData(other).stationRegistry());
    }

    private static ServerLevel visibleLevel(ServerLevel owner, TransitRecord flight) {
        return flight.isRiftAscent() ? departureLevel(owner, flight.riftDeparture()) : owner;
    }

    private static void tickLevel(ServerLevel level) {
        LogisticsSavedData data = LogisticsSavedData.getOrCreate(level);
        tickBootstrapChunkLoaders(level, data);

        VirtualTransitEngine engine = data.engine();
        if (engine.activeTransits().isEmpty()) {
            return;
        }

        // 1. Sync rider state from any materialized boats (e.g. if player dismounted mid-voyage)
        for (TransitRecord rec : engine.activeTransits()) {
            if (rec.vehicleKind().isBoat()) {
                Entity live = findLiveEntity(level, rec.id());
                if (live instanceof ElectricCargoBoatEntity boat) {
                    boolean seated = !boat.getPassengers().isEmpty();
                    if (rec.hasRider() != seated) {
                        rec.setHasRider(seated);
                        data.setDirty();
                    }
                }
            }
        }

        WaterGrid loadedWater = LevelWaterGrid.loadedOnly(level);
        AirspaceRouter.HeightSampler heightSampler = LevelWaterGrid.heightSampler(level);

        VirtualTransitEngine.TransitWorldBridge bridge = new VirtualTransitEngine.TransitWorldBridge() {
            @Override
            public boolean vehicleAvailable(TransitRecord flight) {
                return data.cargoAvailable(flight.id()) && DroneStacks.available(level, flight);
            }

            @Override
            public boolean isChunkLoaded(int chunkX, int chunkZ) {
                return TreraNative.isChunkEntityTicking(level, chunkX, chunkZ);
            }

            @Override
            public VirtualTransitEngine riftEngine(String dimension) {
                ServerLevel other = departureLevel(level, dimension);
                return other == null ? null : getData(other).engine();
            }

            @Override
            public boolean isRiftAscentLoaded(TransitRecord flight) {
                ServerLevel other = visibleLevel(level, flight);
                Vec3d p = flight.currentPos();
                return other != null && TreraNative.isChunkEntityTicking(other, p.chunkX(), p.chunkZ());
            }

            @Override
            public void crossRift(TransitRecord flight) {
                ServerLevel other = visibleLevel(level, flight);
                if (other != null) {
                    dematerializeEntity(other, data, flight);
                    DroneLinks.flash(other, flight.waypoints().get(1));
                }
                DroneLinks.flash(level, flight.waypoints().get(2));
            }

            @Override
            public boolean tryUnloadAtTarget(TransitRecord transit) {
                return handleUnloadAtTarget(level, data, transit).completed();
            }

            @Override
            public VirtualTransitEngine.UnloadReport tryUnloadDetailedAtTarget(TransitRecord transit) {
                return handleUnloadAtTarget(level, data, transit);
            }

            @Override
            public boolean tryPayReturnAtTarget(TransitRecord transit, EnergyCost returnCost) {
                boolean paid = handlePayReturnAtTarget(level, transit, returnCost);
                if (paid && transit.isRift()) {
                    // The return reservation and empty flight are persisted together in the home world.
                    getData(departureLevel(level, transit.riftDeparture())).setDirty();
                }
                return paid;
            }

            @Override
            public WaterGrid waterGrid() {
                return loadedWater;
            }

            @Override
            public AirspaceRouter.HeightSampler heightSampler() {
                return heightSampler;
            }

            @Override
            public boolean isStationPresent(BlockPos3i pos, StationType expectedType) {
                BlockPos blockPos = LogisticsSavedData.toBlockPos(pos);
                if (!level.hasChunkAt(blockPos)) {
                    return true;
                }
                if (expectedType == StationType.SMART_PORT) {
                    return level.getBlockEntity(blockPos) instanceof SmartPortBlockEntity port && !port.isRemoved();
                }
                return level.getBlockEntity(blockPos) instanceof CargoStationBlockEntity station
                        && station.stationType() == expectedType && !station.isRemoved();
            }
        };

        VirtualTransitEngine.TickReport report = engine.tick(bridge);

        // 2. Process return departures (release parked waiting drone from target roof bay)
        for (TransitRecord rec : report.returnDeparted()) {
            if (rec.isRift()) {
                data.removeCargo(rec.id());
            }
            if (rec.vehicleKind().isDrone()) {
                BlockPos targetPos = LogisticsSavedData.toBlockPos(rec.targetPos());
                if (level.hasChunkAt(targetPos)
                        && level.getBlockEntity(targetPos) instanceof CargoStationBlockEntity station) {
                    station.clearWaitingReturnBay(rec.id());
                    station.setStatusKey("status.trera.returning");
                }
            }
        }

        // 3. Process drones that entered WAITING_RETURN_ENERGY: dematerialize airborne entity & show parked on pad
        for (TransitRecord rec : engine.activeTransits()) {
            if (rec.vehicleKind().isDrone() && rec.phase() == TransitPhase.WAITING_RETURN_ENERGY) {
                dematerializeEntity(level, data, rec);
                BlockPos targetPos = LogisticsSavedData.toBlockPos(rec.targetPos());
                if (level.hasChunkAt(targetPos)
                        && level.getBlockEntity(targetPos) instanceof CargoStationBlockEntity station) {
                    station.setWaitingReturnBay(rec.targetBay(), rec.id(), rec.vehicleKind());
                    station.setStatusKey("status.trera.waiting_return_energy");
                }
            }
        }

        // 4. Materialize entities entering loaded chunks (skipping waiting-return drones parked on roof)
        for (TransitRecord rec : report.toMaterialize()) {
            if (rec.vehicleKind().isDrone() && rec.phase() == TransitPhase.WAITING_RETURN_ENERGY) {
                continue;
            }
            ensureMaterialized(visibleLevel(level, rec), data, rec);
        }

        // 5. Sync materialized entity positions/velocities/yaw smoothly
        for (TransitRecord rec : report.toSync()) {
            if (rec.vehicleKind().isDrone() && rec.phase() == TransitPhase.WAITING_RETURN_ENERGY) {
                continue;
            }
            ServerLevel visible = visibleLevel(level, rec);
            if (rec.isRiftAscent()) {
                DroneLinks.charge(visible, rec);
            }
            Entity entity = ensureMaterialized(visible, data, rec);
            if (entity != null) {
                syncPhysicalEntity(entity, rec);
            }
        }

        // 6. Cleanly dematerialize entities leaving loaded chunks (without dropping cargo!)
        for (TransitRecord rec : report.toDematerialize()) {
            ServerLevel visible = visibleLevel(level, rec);
            if (visible != null) {
                dematerializeEntity(visible, data, rec);
            }
        }

        // 7. Complete finished journeys (dock boat or park drone in final destination bay)
        for (TransitRecord rec : report.completed()) {
            handleCompletedTransit(level, data, rec);
        }

        if (report.dirty()) {
            data.setDirty();
        }
    }

    private static int countItems(List<ItemStack> stacks) {
        int total = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static VirtualTransitEngine.UnloadReport handleUnloadAtTarget(
            ServerLevel level,
            LogisticsSavedData data,
            TransitRecord transit
    ) {
        BlockPos targetBlock = LogisticsSavedData.toBlockPos(transit.targetPos());
        List<ItemStack> cargo = data.getCargo(transit.id());

        // If physical boat is loaded, pull any live items from the boat's hold into cargo list first
        if (transit.vehicleKind().isBoat()) {
            Entity live = findLiveEntity(level, transit.id());
            if (live instanceof ElectricCargoBoatEntity boat) {
                for (int i = 0; i < boat.getContainerSize(); i++) {
                    ItemStack slotStack = boat.getItem(i);
                    if (!slotStack.isEmpty()) {
                        cargo.add(slotStack.copy());
                        boat.setItem(i, ItemStack.EMPTY);
                    }
                }
            }
        }
        int beforeCount = countItems(cargo);

        if (transit.vehicleKind().isBoat()) {
            if (!(level.getBlockEntity(targetBlock) instanceof SmartPortBlockEntity targetPort)) {
                // Target Smart Port was broken while boat was en route: keep cargo safely on boat and finish
                return new VirtualTransitEngine.UnloadReport(true, 0, beforeCount);
            }
            List<ItemStack> overflow = targetPort.receiveIncomingCargo(level, cargo);
            cargo.clear();
            cargo.addAll(overflow);
            data.setDirty();
            int remainingCount = countItems(cargo);
            int acceptedCount = Math.max(0, beforeCount - remainingCount);
            if (cargo.isEmpty()) {
                targetPort.setStatusKey("status.trera.arrived");
                return new VirtualTransitEngine.UnloadReport(true, acceptedCount, 0);
            }
            targetPort.setStatusKey("status.trera.unloading");
            return new VirtualTransitEngine.UnloadReport(false, acceptedCount, remainingCount);
        } else {
            if (!(level.getBlockEntity(targetBlock) instanceof CargoStationBlockEntity targetStation)) {
                // Target Cargo Station was broken while drone was en route: drop cargo safely at target position
                for (ItemStack stack : cargo) {
                    if (!stack.isEmpty()) {
                        Containers.dropItemStack(level, targetBlock.getX() + 0.5, targetBlock.getY() + 1.0, targetBlock.getZ() + 0.5, stack);
                    }
                }
                cargo.clear();
                data.setDirty();
                return new VirtualTransitEngine.UnloadReport(true, beforeCount, 0);
            }
            List<ItemStack> overflow = targetStation.receiveIncomingCargo(level, cargo);
            cargo.clear();
            cargo.addAll(overflow);
            data.setDirty();
            int remainingCount = countItems(cargo);
            int acceptedCount = Math.max(0, beforeCount - remainingCount);
            if (cargo.isEmpty()) {
                targetStation.setStatusKey("status.trera.arrived");
                return new VirtualTransitEngine.UnloadReport(true, acceptedCount, 0);
            }
            targetStation.setStatusKey("status.trera.unloading");
            return new VirtualTransitEngine.UnloadReport(false, acceptedCount, remainingCount);
        }
    }

    private static boolean handlePayReturnAtTarget(
            ServerLevel level,
            TransitRecord transit,
            EnergyCost returnCost
    ) {
        BlockPos targetBlock = LogisticsSavedData.toBlockPos(transit.targetPos());
        if (transit.vehicleKind().isDrone()) {
            if (level.getBlockEntity(targetBlock) instanceof CargoStationBlockEntity targetStation) {
                boolean paid = targetStation.tryPayReturnEnergy(returnCost);
                if (!paid && targetStation instanceof EnergyStationPort port && returnCost.feCost() <= port.feCapacity()) {
                    port.batteries().requestReturnPower(level);
                }
                return paid;
            }
            return false;
        }
        if (level.getBlockEntity(targetBlock) instanceof SmartPortBlockEntity targetPort) {
            return targetPort.tryPayReturnEnergy(returnCost);
        }
        return false;
    }

    private static void tickBootstrapChunkLoaders(ServerLevel level, LogisticsSavedData data) {
        if (BOOTSTRAPPED_LEVELS.add(level)) {
            Set<BlockPos3i> persisted = data.getChunkLoadedStations();
            if (!persisted.isEmpty()) {
                Map<BlockPos3i, Integer> pending = BOOTSTRAP_LEASES.computeIfAbsent(level, ignored -> new HashMap<>());
                for (BlockPos3i pos : persisted) {
                    LogisticsChunkTickets.holdArea3x3(level, new ChunkPos(pos.chunkX(), pos.chunkZ()));
                    pending.put(pos, BOOTSTRAP_CHUNK_LOADER_TTL_TICKS);
                }
            }
        }
        Map<BlockPos3i, Integer> pending = BOOTSTRAP_LEASES.get(level);
        if (pending == null || pending.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<BlockPos3i, Integer>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos3i, Integer> entry = it.next();
            BlockPos3i pos = entry.getKey();
            int remaining = entry.getValue() - 1;
            ChunkPos center = new ChunkPos(pos.chunkX(), pos.chunkZ());
            boolean chunkTicking = TreraNative.isChunkEntityTicking(level, pos.chunkX(), pos.chunkZ());
            boolean releaseNow = false;
            boolean keepPersisted = true;
            if (chunkTicking) {
                BlockPos bp = LogisticsSavedData.toBlockPos(pos);
                if (level.getBlockEntity(bp) instanceof AbstractLogisticsStationBlockEntity station
                        && !station.isRemoved()) {
                    if (station.isChunkLoaderActive()) {
                        // Station has re-acquired its own ref-counted lease; drop our bootstrap lease
                        releaseNow = true;
                        keepPersisted = true;
                    } else if (!station.getEvaluatedUpgrades().shouldChunkLoad(station.getStoredFe())) {
                        // Station lacks upgrade or FE; drop lease and clear persisted entry
                        releaseNow = true;
                        keepPersisted = false;
                    }
                } else {
                    // Station was removed offline
                    releaseNow = true;
                    keepPersisted = false;
                }
            }
            if (releaseNow || remaining <= 0) {
                LogisticsChunkTickets.releaseArea3x3(level, center);
                if (!keepPersisted) {
                    data.setChunkLoaderStation(pos, false);
                }
                it.remove();
            } else {
                entry.setValue(remaining);
            }
        }
        if (pending.isEmpty()) {
            BOOTSTRAP_LEASES.remove(level);
        }
    }

    private static void handleCompletedTransit(
            ServerLevel level,
            LogisticsSavedData data,
            TransitRecord rec
    ) {
        List<ItemStack> remainingCargo = data.removeCargo(rec.id());

        if (rec.vehicleKind().isBoat()) {
            BlockPos3i finalStationPos = rec.finalStationPos();
            Optional<StationEntry> station = data.stationRegistry().get(finalStationPos);
            Vec3d dockPos = station
                    .map(StationEntry::waterBerthPos)
                    .map(BlockPos3i::waterSurfaceCenter)
                    .orElse(rec.currentPos());

            Entity entity = ensureMaterialized(level, data, rec);
            if (entity instanceof ElectricCargoBoatEntity boat) {
                boat.setPos(dockPos.x(), dockPos.y(), dockPos.z());
                boat.setDeltaMovement(Vec3.ZERO);
                boat.setAutonomousTransit(false, null, 0);
                // Put any undelivered cargo (if target port was broken) back into the boat hold
                for (ItemStack stack : remainingCargo) {
                    ItemStack overflow = boat.insertCargoStack(stack);
                    if (!overflow.isEmpty()) {
                        Containers.dropItemStack(level, dockPos.x(), dockPos.y(), dockPos.z(), overflow);
                    }
                }
            }
            Map<UUID, Entity> map = LIVE_ENTITIES.get(level);
            if (map != null) {
                map.remove(rec.id());
            }
        } else {
            // Drone completed journey: dematerialize airborne entity and park drone item in final station bay
            dematerializeEntity(level, data, rec);
            BlockPos targetBlock = LogisticsSavedData.toBlockPos(rec.targetPos());
            if (level.hasChunkAt(targetBlock)
                    && level.getBlockEntity(targetBlock) instanceof CargoStationBlockEntity targetStation) {
                targetStation.clearWaitingReturnBay(rec.id());
            }
            BlockPos3i finalStationPos = rec.finalStationPos();
            int finalBay = rec.finalBay();
            BlockPos finalBlock = LogisticsSavedData.toBlockPos(finalStationPos);
            ItemStack droneStack = DroneStacks.restore(level, rec);

            boolean parked = false;
            if (level.hasChunkAt(finalBlock)
                    && level.getBlockEntity(finalBlock) instanceof CargoStationBlockEntity station
                    && !station.isRemoved()) {
                parked = station.parkReturningOrArrivingDrone(finalBay, droneStack);
                if (parked) {
                    station.setStatusKey("status.trera.docked");
                }
            }
            if (!parked && !droneStack.isEmpty()) {
                Vec3d p = rec.currentPos();
                Containers.dropItemStack(level, p.x(), p.y(), p.z(), droneStack);
            }
            for (ItemStack stack : remainingCargo) {
                if (!stack.isEmpty()) {
                    Vec3d p = rec.currentPos();
                    Containers.dropItemStack(level, p.x(), p.y(), p.z(), stack);
                }
            }
        }
    }

    private static Entity ensureMaterialized(
            ServerLevel level,
            LogisticsSavedData data,
            TransitRecord rec
    ) {
        Entity existing = findLiveEntity(level, rec.id());
        if (existing != null) {
            return existing;
        }

        // Rebind to an existing loaded entity matching transitId (e.g. after server restart)
        Vec3d pos = rec.currentPos();
        AABB searchBox = new AABB(
                pos.x() - 8.0, pos.y() - 8.0, pos.z() - 8.0,
                pos.x() + 8.0, pos.y() + 8.0, pos.z() + 8.0
        );
        if (rec.vehicleKind().isBoat()) {
            List<ElectricCargoBoatEntity> boats = level.getEntitiesOfClass(
                    ElectricCargoBoatEntity.class,
                    searchBox,
                    b -> rec.id().equals(b.getTransitId())
            );
            if (!boats.isEmpty()) {
                ElectricCargoBoatEntity found = boats.get(0);
                int gen = rec.advanceEntityGeneration();
                found.setAutonomousTransit(true, rec.id(), gen);
                bindLiveEntity(level, rec.id(), found);
                // Discard any stale duplicates found in the same box
                for (int i = 1; i < boats.size(); i++) {
                    boats.get(i).setDematerializing(true);
                    boats.get(i).discard();
                }
                data.setDirty();
                return found;
            }
            ElectricCargoBoatEntity spawned = new ElectricCargoBoatEntity(
                    TreraRegistries.ELECTRIC_CARGO_BOAT_ENTITY.get(),
                    level
            );
            spawned.setPos(pos.x(), pos.y(), pos.z());
            spawned.setYRot(rec.yaw());
            int gen = rec.advanceEntityGeneration();
            spawned.setAutonomousTransit(true, rec.id(), gen);
            if (level.addFreshEntity(spawned)) {
                bindLiveEntity(level, rec.id(), spawned);
                data.setDirty();
                return spawned;
            }
            return null;
        } else {
            List<CargoDroneEntity> drones = level.getEntitiesOfClass(
                    CargoDroneEntity.class,
                    searchBox,
                    d -> rec.id().equals(d.getTransitId())
            );
            if (!drones.isEmpty()) {
                CargoDroneEntity found = drones.get(0);
                found.configureTransit(rec.id(), rec.vehicleKind() == VehicleKind.HEAVY_DRONE, true);
                bindLiveEntity(level, rec.id(), found);
                return found;
            }
            CargoDroneEntity spawned = new CargoDroneEntity(
                    TreraRegistries.CARGO_DRONE_ENTITY.get(),
                    level
            );
            spawned.setPos(pos.x(), pos.y(), pos.z());
            spawned.setYRot(rec.yaw());
            spawned.setDeployment(DroneFlight.deployment(rec));
            spawned.configureTransit(rec.id(), rec.vehicleKind() == VehicleKind.HEAVY_DRONE, true);
            if (level.addFreshEntity(spawned)) {
                bindLiveEntity(level, rec.id(), spawned);
                return spawned;
            }
            return null;
        }
    }

    private static void syncPhysicalEntity(Entity entity, TransitRecord rec) {
        Vec3d target = rec.currentPos();
        double dx = target.x() - entity.getX();
        double dy = target.y() - entity.getY();
        double dz = target.z() - entity.getZ();
        entity.setYRot(rec.yaw());
        entity.setYHeadRot(rec.yaw());
        entity.setDeltaMovement(dx, dy, dz);
        entity.setPos(target.x(), target.y(), target.z());
        for (Entity passenger : entity.getPassengers()) {
            entity.positionRider(passenger);
        }
        TreraNative.markEntityMoved(entity);
        if (entity instanceof ElectricCargoBoatEntity boat) {
            boat.setAutonomousTransit(true, rec.id(), rec.entityGeneration());
            boat.setPaddleState(true, true);
        } else if (entity instanceof CargoDroneEntity drone) {
            drone.setAirborne(rec.phase().isMoving());
            drone.setDeployment(DroneFlight.deployment(rec));
        }
    }

    private static void dematerializeEntity(
            ServerLevel level,
            LogisticsSavedData data,
            TransitRecord rec
    ) {
        Map<UUID, Entity> map = LIVE_ENTITIES.get(level);
        Entity entity = map != null ? map.remove(rec.id()) : null;
        if (entity == null) {
            // Also check world near current position in case entity loaded from disk before tracking
            Vec3d pos = rec.currentPos();
            AABB box = new AABB(
                    pos.x() - 6.0, pos.y() - 6.0, pos.z() - 6.0,
                    pos.x() + 6.0, pos.y() + 6.0, pos.z() + 6.0
            );
            if (rec.vehicleKind().isBoat()) {
                var list = level.getEntitiesOfClass(
                        ElectricCargoBoatEntity.class, box, b -> rec.id().equals(b.getTransitId()));
                if (!list.isEmpty()) {
                    entity = list.get(0);
                }
            } else {
                var list = level.getEntitiesOfClass(
                        CargoDroneEntity.class, box, d -> rec.id().equals(d.getTransitId()));
                if (!list.isEmpty()) {
                    entity = list.get(0);
                }
            }
        }
        if (entity == null || entity.isRemoved()) {
            return;
        }
        if (entity instanceof ElectricCargoBoatEntity boat) {
            if (!boat.getPassengers().isEmpty()) {
                // Never dematerialize while carrying a seated player
                bindLiveEntity(level, rec.id(), boat);
                return;
            }
            // Capture any items left in the boat's physical hold before clean dematerialization
            List<ItemStack> cargo = data.getCargo(rec.id());
            for (int i = 0; i < boat.getContainerSize(); i++) {
                ItemStack s = boat.getItem(i);
                if (!s.isEmpty()) {
                    cargo.add(s.copy());
                    boat.setItem(i, ItemStack.EMPTY);
                }
            }
            boat.setDematerializing(true);
            boat.discard();
        } else if (entity instanceof CargoDroneEntity drone) {
            drone.setDematerializing(true);
            drone.discard();
        }
    }

    /**
     * Live {@link LogisticsNetworkBackend} backed by a {@link ServerLevel} and its persistent
     * {@link LogisticsSavedData}, supporting unloaded-chunk station listing, live loaded BE
     * enrichment, active transit telemetry/ETA queries, target updates, and programmatic dispatch.
     */
    private static final class ServerLevelNetworkBackend implements LogisticsNetworkBackend {

        private final ServerLevel level;
        private final String dimensionId;

        private ServerLevelNetworkBackend(ServerLevel level) {
            this.level = level;
            this.dimensionId = TreraNative.dimensionId(level);
        }

        @Override
        public String dimensionId() {
            return dimensionId;
        }

        @Override
        public StationRegistry stationRegistry() {
            return getData(level).stationRegistry();
        }

        @Override
        public VirtualTransitEngine transitEngine() {
            return getData(level).engine();
        }

        @Override
        public List<StationStatusView> listStations() {
            StationRegistry registry = stationRegistry();
            List<StationEntry> entries = registry.snapshot();
            List<StationStatusView> views = new ArrayList<>(entries.size());
            for (StationEntry entry : entries) {
                views.add(toStatusView(registry, entry));
            }
            return Collections.unmodifiableList(views);
        }

        @Override
        public Optional<StationStatusView> getStation(BlockPos3i pos) {
            if (pos == null) {
                return Optional.empty();
            }
            StationRegistry registry = stationRegistry();
            return registry.get(pos).map(entry -> toStatusView(registry, entry));
        }

        private StationStatusView toStatusView(StationRegistry registry, StationEntry entry) {
            BlockPos3i pos = entry.pos();
            String typeId = registry.stationTypeIdOf(pos).orElse(entry.type().blockId());
            Map<String, String> ext = registry.customExtensionsOf(pos);
            Map<String, String> meta = ext.isEmpty() ? new LinkedHashMap<>() : new LinkedHashMap<>(ext);
            meta.putIfAbsent("blockId", entry.type().blockId());

            int cx = pos.chunkX();
            int cz = pos.chunkZ();
            boolean loaded = level.hasChunk(cx, cz) && TreraNative.isChunkEntityTicking(level, cx, cz);
            if (loaded) {
                BlockPos bp = LogisticsSavedData.toBlockPos(pos);
                if (level.getBlockEntity(bp) instanceof AbstractLogisticsStationBlockEntity station
                        && !station.isRemoved()) {
                    String rfChipId = "";
                    meta.put("trera:batteries", Integer.toString(station.availableSingleUseBatteries()));
                    if (station instanceof SmartPortBlockEntity port) {
                        boolean ready = port.findDockedBoat(level).isPresent();
                        meta.put("trera:ready_vehicle", ready ? "trera:electric_cargo_boat" : "");
                    }
                    if (station instanceof CargoStationBlockEntity cargo) {
                        meta.put("trera:ready_vehicle", cargo.readyVehicleId());
                        meta.put("trera:signal_amplifiers", Integer.toString(cargo.getUpgrades().signalAmplifierCount()));
                        meta.put("trera:target_dimension", cargo.getTargetDimension());
                        rfChipId = cargo.installedRfChipSpec().map(RfChipSpec::itemId).orElse("");
                    }
                    BlockPos configuredTarget = station.getTargetPos();
                    return new StationStatusView(
                            dimensionId,
                            pos,
                            typeId,
                            entry.type(),
                            station.getStationName(),
                            entry.waterBerthPos(),
                            entry.maxDroneBays(),
                            entry.dockedDrones(),
                            entry.reservedInboundDrones(),
                            entry.freeBays(),
                            true,
                            station.getStoredFe(),
                            station.getMaxFe(),
                            rfChipId,
                            configuredTarget == null ? null : LogisticsSavedData.toPos3i(configuredTarget),
                            station.isAutoReturn(),
                            meta
                    );
                }
            }
            return StationStatusView.fromStationEntry(dimensionId, entry, typeId, meta);
        }

        @Override
        public boolean updateStationTarget(BlockPos3i stationPos, BlockPos3i targetPos, Boolean autoReturn) {
            if (stationPos == null) {
                return false;
            }
            int cx = stationPos.chunkX();
            int cz = stationPos.chunkZ();
            if (!level.hasChunk(cx, cz) || !TreraNative.isChunkEntityTicking(level, cx, cz)) {
                return false;
            }
            BlockPos bp = LogisticsSavedData.toBlockPos(stationPos);
            if (!(level.getBlockEntity(bp) instanceof AbstractLogisticsStationBlockEntity station)
                    || station.isRemoved()) {
                return false;
            }
            station.setTargetPos(targetPos == null ? null : LogisticsSavedData.toBlockPos(targetPos));
            if (autoReturn != null) {
                station.setAutoReturn(autoReturn);
            }
            return true;
        }

        @Override
        public NetworkDispatchOutcome dispatch(NetworkDispatchRequest request) {
            if (request == null || !request.requesterId().startsWith("mnera:")) {
                return dispatchOnce(request);
            }
            return getData(level).dispatchOnce(request.requesterId(), () -> dispatchOnce(request));
        }

        private NetworkDispatchOutcome dispatchOnce(NetworkDispatchRequest request) {
            if (request == null || request.originPos() == null) {
                return NetworkDispatchOutcome.fail(DispatchFailure.NO_TARGET);
            }
            BlockPos3i origin = request.originPos();
            int cx = origin.chunkX();
            int cz = origin.chunkZ();
            if (!level.hasChunk(cx, cz) || !TreraNative.isChunkEntityTicking(level, cx, cz)) {
                return NetworkDispatchOutcome.fail(
                        DispatchFailure.NO_VEHICLE,
                        DispatchFailure.NO_VEHICLE.translationKey(),
                        "Origin station chunk is unloaded"
                );
            }
            BlockPos originBlock = LogisticsSavedData.toBlockPos(origin);
            if (!(level.getBlockEntity(originBlock) instanceof AbstractLogisticsStationBlockEntity station)
                    || station.isRemoved()) {
                return NetworkDispatchOutcome.fail(
                        DispatchFailure.TARGET_NOT_FOUND,
                        DispatchFailure.TARGET_NOT_FOUND.translationKey(),
                        "Origin station block entity not found"
                );
            }

            // Validate explicit vehicleId compatibility if requested
            if (request.vehicleId() != null) {
                Optional<VehicleSpec> requestedSpec = TransiteraApi.vehicles().get(request.vehicleId());
                if (requestedSpec.isEmpty()) {
                    return NetworkDispatchOutcome.fail(
                            DispatchFailure.INVALID_VEHICLE_FOR_STATION,
                            DispatchFailure.INVALID_VEHICLE_FOR_STATION.translationKey(),
                            "Unknown vehicleId: " + request.vehicleId()
                    );
                }
                boolean expectedAirborne = station instanceof CargoStationBlockEntity;
                if (requestedSpec.get().airborne() != expectedAirborne) {
                    return NetworkDispatchOutcome.fail(
                            DispatchFailure.INVALID_VEHICLE_FOR_STATION,
                            DispatchFailure.INVALID_VEHICLE_FOR_STATION.translationKey(),
                            "Vehicle " + request.vehicleId() + " incompatible with " + station.stationType()
                    );
                }
            }

            BlockPos previousTarget = station.getTargetPos();
            String previousDimension = station.getTargetDimension();
            boolean previousAutoReturn = station.isAutoReturn();
            boolean overrideTarget = request.targetPos() != null;
            boolean overrideAutoReturn = request.autoReturn() != null;

            VirtualTransitEngine.DispatchResult result;
            try {
                if (overrideTarget) {
                    BlockPos overrideBp = LogisticsSavedData.toBlockPos(request.targetPos());
                    if (!overrideBp.equals(previousTarget) || !previousDimension.isEmpty()) {
                        station.setTargetPos(overrideBp);
                    }
                }
                if (overrideAutoReturn && request.autoReturn() != previousAutoReturn) {
                    station.setAutoReturn(request.autoReturn());
                }

                if (station instanceof SmartPortBlockEntity port) {
                    result = port.tryDispatch(level, request.ignoreRedstone(), request.remoteTriggered());
                } else if (station instanceof CargoStationBlockEntity cargo) {
                    result = cargo.tryDispatch(level, request.ignoreRedstone(), request.remoteTriggered(), request.vehicleId());
                } else {
                    return NetworkDispatchOutcome.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
                }
            } finally {
                String postStatus = station.getStatusKey();
                if (overrideTarget) {
                    BlockPos currentTarget = station.getTargetPos();
                    if (!previousDimension.isEmpty() || (previousTarget == null && currentTarget != null)
                            || (previousTarget != null && !previousTarget.equals(currentTarget))) {
                        station.setTargetAddress(previousTarget, previousDimension);
                    }
                }
                if (overrideAutoReturn && station.isAutoReturn() != previousAutoReturn) {
                    station.setAutoReturn(previousAutoReturn);
                }
                station.setStatusKey(postStatus);
            }

            if (result.isSuccess()) {
                TransitStatusView view = TransitStatusView.fromTransitRecord(dimensionId, result.transit());
                return NetworkDispatchOutcome.ok(view, result.payment());
            }

            DispatchFailure failure = result.failure();
            String failureKey = failure.translationKey();
            if (failure == DispatchFailure.EVENT_CANCELLED) {
                String customReason = getData(level).engine().lastCancellationReason();
                if (!customReason.isBlank()) {
                    failureKey = customReason;
                }
            }
            return NetworkDispatchOutcome.fail(failure, failureKey, "");
        }

        @Override
        public boolean cancelTransit(UUID transitId, TransitCancelEvent.CancelReason reason) {
            if (transitId == null || transitEngine().getTransit(transitId).isEmpty()) {
                return false;
            }
            if (!getData(level).cargoAvailable(transitId)) return false;
            TransitRecord flight = getData(level).engine().getTransit(transitId).orElseThrow();
            ServerLevel visible = visibleLevel(level, flight);
            if (visible == null) {
                return false;
            }
            Vec3d pos = flight.currentPos();
            if (flight.vehicleKind().isDrone()) {
                var vehicle = DroneStacks.restore(level, flight);
                if (vehicle.isEmpty()) return false;
                Containers.dropItemStack(visible, pos.x(), pos.y(), pos.z(), vehicle);
            }
            for (ItemStack stack : cancelAndTakeCargo(level, transitId, reason)) {
                Containers.dropItemStack(visible, pos.x(), pos.y(), pos.z(), stack);
            }
            return true;
        }
    }
}
