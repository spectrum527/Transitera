package com.transitera.trera.api.routing;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.core.AirspaceRoute;
import com.transitera.trera.core.AirspaceRouter;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.WaterPathResult;
import com.transitera.trera.core.WaterPathfinder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Thread-safe registry managing custom {@link RoutePlanner} implementations and
 * {@link AirspaceNoFlyZone} volumes with deterministic priority fallback to Transitera's built-in
 * {@link WaterPathfinder} and {@link AirspaceRouter}.
 */
public final class RoutePlannerRegistry {

    private static final Comparator<RoutePlanner> PLANNER_ORDER = Comparator
            .comparingInt(RoutePlanner::priority)
            .thenComparing(p -> normalizeId(p.plannerId()));

    private static final RoutePlannerRegistry GLOBAL = new RoutePlannerRegistry();

    /** @return shared global {@link RoutePlannerRegistry} instance */
    public static RoutePlannerRegistry global() {
        return GLOBAL;
    }

    private final List<RoutePlanner> planners = new ArrayList<>();
    private final Map<String, AirspaceNoFlyZone> noFlyZones = new LinkedHashMap<>();

    /** Creates an isolated route planner registry. */
    public RoutePlannerRegistry() {
    }

    /**
     * Registers or replaces a {@link RoutePlanner} keyed by its normalized {@code plannerId}.
     *
     * @param planner custom route planner
     */
    public synchronized void register(RoutePlanner planner) {
        Objects.requireNonNull(planner, "planner");
        String normId = normalizeId(planner.plannerId());
        if (normId.isEmpty()) {
            throw new IllegalArgumentException("RoutePlanner.plannerId() must not be blank");
        }
        RegistrationScope.replace(this, planners, normId, existing -> normalizeId(existing.plannerId()).equals(normId), planner, PLANNER_ORDER);
    }

    /** Removes a custom {@link RoutePlanner} by ID. */
    public synchronized boolean unregister(String plannerId) {
        String normId = normalizeId(plannerId);
        if (normId.isEmpty()) {
            return false;
        }
        return planners.removeIf(existing -> normalizeId(existing.plannerId()).equals(normId));
    }

    /** Returns all registered custom planners in deterministic priority order. */
    public synchronized List<RoutePlanner> allPlanners() {
        return Collections.unmodifiableList(new ArrayList<>(planners));
    }

    /** Registers or replaces an {@link AirspaceNoFlyZone} keyed by its normalized {@code zoneId}. */
    public synchronized void registerNoFlyZone(AirspaceNoFlyZone zone) {
        Objects.requireNonNull(zone, "zone");
        RegistrationScope.put(this, noFlyZones, zone.zoneId(), zone);
    }

    /** Removes an {@link AirspaceNoFlyZone} by ID. */
    public synchronized boolean unregisterNoFlyZone(String zoneId) {
        String normId = normalizeId(zoneId);
        return !normId.isEmpty() && noFlyZones.remove(normId) != null;
    }

    /** Returns all registered no-fly zones across all dimensions. */
    public synchronized List<AirspaceNoFlyZone> noFlyZones() {
        return Collections.unmodifiableList(new ArrayList<>(noFlyZones.values()));
    }

    /** Returns all registered no-fly zones applicable to {@code dimensionId}. */
    public synchronized List<AirspaceNoFlyZone> noFlyZonesFor(String dimensionId) {
        if (noFlyZones.isEmpty()) {
            return List.of();
        }
        List<AirspaceNoFlyZone> matching = new ArrayList<>();
        for (AirspaceNoFlyZone zone : noFlyZones.values()) {
            if (zone.appliesToDimension(dimensionId)) {
                matching.add(zone);
            }
        }
        return Collections.unmodifiableList(matching);
    }

    /**
     * Plans a route for {@code request} by trying matching custom {@link RoutePlanner}s in priority
     * order and falling back to built-in {@link WaterPathfinder} (watercraft) or
     * {@link AirspaceRouter} (airborne drones, honoring {@link AirspaceNoFlyZone}s).
     *
     * @param request route request
     * @return handled {@link RoutePlanner.RoutePlanResult}
     */
    public RoutePlanner.RoutePlanResult planRoute(RoutePlanner.RouteRequest request) {
        Objects.requireNonNull(request, "request");
        List<RoutePlanner> plannerSnapshot;
        List<AirspaceNoFlyZone> dimNoFlyZones;
        synchronized (this) {
            plannerSnapshot = new ArrayList<>(planners);
            dimNoFlyZones = noFlyZonesFor(request.dimensionId());
        }

        for (RoutePlanner planner : plannerSnapshot) {
            if (planner.supports(request)) {
                RoutePlanner.RoutePlanResult result = planner.plan(request);
                if (result != null && result.handled()) {
                    return result;
                }
            }
        }

        return planBuiltIn(request, dimNoFlyZones);
    }

    /** Clears all custom planners and no-fly zones. */
    public synchronized void resetToDefaults() {
        planners.clear();
        noFlyZones.clear();
    }

    private static RoutePlanner.RoutePlanResult planBuiltIn(
            RoutePlanner.RouteRequest request,
            List<AirspaceNoFlyZone> dimNoFlyZones
    ) {
        boolean airborne;
        if (request.vehicleKind() != null) {
            airborne = request.vehicleKind().isDrone();
        } else {
            Optional<VehicleSpec> spec = TransiteraApi.vehicles().get(request.vehicleId());
            airborne = spec.map(VehicleSpec::airborne).orElse(false);
        }

        if (!airborne) {
            if (request.originBerth() == null || request.targetBerth() == null || request.waterGrid() == null) {
                return RoutePlanner.RoutePlanResult.fail(DispatchFailure.NO_WATER_BERTH, "Missing water berth or grid");
            }
            int maxNodes = TransiteraApi.config().waterPathfindMaxNodes();
            WaterPathResult path = WaterPathfinder.findPath(
                    request.waterGrid(),
                    request.originBerth(),
                    request.targetBerth(),
                    maxNodes,
                    true
            );
            if (!path.connected()) {
                return RoutePlanner.RoutePlanResult.fail(path.failure(), "Waterway disconnected");
            }
            return RoutePlanner.RoutePlanResult.ok(path.waypoints(), 0);
        }

        int sampledY = AirspaceRouter.sampleMaxObstacleY(
                request.originPos(),
                request.targetPos(),
                request.heightSampler()
        );
        int maxObstacleY = request.returnLeg()
                ? Math.max(request.cachedMaxObstacleY(), sampledY)
                : sampledY;
        int ceilingY = request.heightSampler() != null
                ? request.heightSampler().ceilingY()
                : Integer.MAX_VALUE;

        AirspaceRoute route = AirspaceRouter.planRoute(
                request.dimensionId(),
                request.originPos(),
                request.originBay(),
                request.targetPos(),
                request.targetBay(),
                maxObstacleY,
                request.laneSlot(),
                ceilingY,
                dimNoFlyZones
        );
        int effectiveMaxObstacleY = Math.max(
                maxObstacleY,
                AirspaceRouter.applyNoFlyZoneClearance(
                        request.dimensionId(),
                        request.originPos(),
                        request.targetPos(),
                        maxObstacleY,
                        dimNoFlyZones)
        );
        return RoutePlanner.RoutePlanResult.ok(route.waypoints(), effectiveMaxObstacleY);
    }

    private static String normalizeId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
