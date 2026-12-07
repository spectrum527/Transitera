package com.transitera.trera.api.routing;

import com.transitera.trera.core.AirspaceRouter;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.core.WaterGrid;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pluggable route planner interface allowing addons to supply custom waterway, airway, or custom
 * transport-mode waypoint planning while preserving deterministic priority fallback to Transitera's
 * built-in {@link com.transitera.trera.core.WaterPathfinder} and {@link AirspaceRouter}.
 */
public interface RoutePlanner {

    /**
     * Unique canonical planner identifier (e.g. {@code "addon:tunnel_router"}).
     *
     * @return non-blank planner ID
     */
    String plannerId();

    /**
     * Deterministic evaluation priority (lower runs earlier). Defaults to {@code 100}.
     *
     * @return priority integer
     */
    default int priority() {
        return 100;
    }

    /**
     * Fast check indicating whether this planner wants to attempt planning {@code request}.
     *
     * @param request route planning inputs
     * @return {@code true} if {@link #plan(RouteRequest)} should be invoked
     */
    boolean supports(RouteRequest request);

    /**
     * Computes a waypoint route for {@code request}. Returning {@link RoutePlanResult#pass()}
     * delegates cleanly to the next lower-priority planner or built-in fallback.
     *
     * @param request route planning inputs
     * @return planning result (never {@code null})
     */
    RoutePlanResult plan(RouteRequest request);

    /**
     * Immutable inputs provided to {@link RoutePlanner} implementations.
     *
     * @param dimensionId        dimension resource key
     * @param vehicleId          canonical lowercase vehicle ID
     * @param vehicleKind        built-in {@link VehicleKind}, or {@code null} for custom vehicles
     * @param originPos          departure station position
     * @param targetPos          destination station position
     * @param originBerth        optional adjacent water berth at origin (watercraft)
     * @param targetBerth        optional adjacent water berth at target (watercraft)
     * @param originBay          origin drone landing pad index ({@code 0..5}), or {@code -1}
     * @param targetBay          target drone landing pad index ({@code 0..5}), or {@code -1}
     * @param laneSlot           concurrent airspace lane slot (drones)
     * @param cachedMaxObstacleY previously sampled max obstacle Y along corridor
     * @param waterGrid          optional navigable water grid
     * @param heightSampler      optional terrain height sampler
     * @param returnLeg          {@code true} when planning a return flight/voyage
     */
    record RouteRequest(
            String dimensionId,
            String vehicleId,
            VehicleKind vehicleKind,
            BlockPos3i originPos,
            BlockPos3i targetPos,
            BlockPos3i originBerth,
            BlockPos3i targetBerth,
            int originBay,
            int targetBay,
            int laneSlot,
            int cachedMaxObstacleY,
            WaterGrid waterGrid,
            AirspaceRouter.HeightSampler heightSampler,
            boolean returnLeg
    ) {

        public RouteRequest {
            dimensionId = dimensionId == null ? "" : dimensionId.trim();
            vehicleId = vehicleId == null ? "" : vehicleId.trim().toLowerCase(Locale.ROOT);
            Objects.requireNonNull(originPos, "originPos");
            Objects.requireNonNull(targetPos, "targetPos");
        }

        /** Convenience factory for a Smart Port watercraft route request. */
        public static RouteRequest forBoat(
                String dimensionId,
                String vehicleId,
                BlockPos3i originPos,
                BlockPos3i targetPos,
                BlockPos3i originBerth,
                BlockPos3i targetBerth,
                WaterGrid waterGrid,
                boolean returnLeg
        ) {
            return new RouteRequest(
                    dimensionId,
                    vehicleId,
                    VehicleKind.ELECTRIC_CARGO_BOAT,
                    originPos,
                    targetPos,
                    originBerth,
                    targetBerth,
                    -1,
                    -1,
                    0,
                    0,
                    waterGrid,
                    null,
                    returnLeg
            );
        }

        /** Convenience factory for a Cargo Station drone route request. */
        public static RouteRequest forDrone(
                String dimensionId,
                String vehicleId,
                VehicleKind vehicleKind,
                BlockPos3i originPos,
                int originBay,
                BlockPos3i targetPos,
                int targetBay,
                int laneSlot,
                int cachedMaxObstacleY,
                AirspaceRouter.HeightSampler heightSampler,
                boolean returnLeg
        ) {
            return new RouteRequest(
                    dimensionId,
                    vehicleId,
                    vehicleKind,
                    originPos,
                    targetPos,
                    null,
                    null,
                    originBay,
                    targetBay,
                    laneSlot,
                    cachedMaxObstacleY,
                    null,
                    heightSampler,
                    returnLeg
            );
        }
    }

    /**
     * Result produced by a {@link RoutePlanner}.
     *
     * @param handled       {@code false} to pass through to the next planner / built-in fallback
     * @param success       {@code true} when a valid non-empty waypoint list was planned
     * @param waypoints     planned 3D waypoints (immutable copy)
     * @param maxObstacleY  resolved max obstacle Y along the route
     * @param failure       failure reason when {@code handled && !success}
     * @param failureDetail optional diagnostic detail
     */
    record RoutePlanResult(
            boolean handled,
            boolean success,
            List<Vec3d> waypoints,
            int maxObstacleY,
            DispatchFailure failure,
            String failureDetail
    ) {

        private static final RoutePlanResult PASS = new RoutePlanResult(false, false, List.of(), 0, null, "");

        public RoutePlanResult {
            waypoints = waypoints == null ? List.of() : List.copyOf(waypoints);
            failureDetail = failureDetail == null ? "" : failureDetail.trim();
        }

        /** Signals that this planner declines to handle the request and delegates to fallback. */
        public static RoutePlanResult pass() {
            return PASS;
        }

        /** Signals a successfully planned route. */
        public static RoutePlanResult ok(List<Vec3d> waypoints) {
            return ok(waypoints, 0);
        }

        /** Signals a successfully planned route along with its sampled {@code maxObstacleY}. */
        public static RoutePlanResult ok(List<Vec3d> waypoints, int maxObstacleY) {
            Objects.requireNonNull(waypoints, "waypoints");
            if (waypoints.isEmpty()) {
                throw new IllegalArgumentException("waypoints must not be empty for successful RoutePlanResult");
            }
            return new RoutePlanResult(true, true, waypoints, maxObstacleY, null, "");
        }

        /** Signals an authoritative route failure without falling back. */
        public static RoutePlanResult fail(DispatchFailure failure, String detail) {
            Objects.requireNonNull(failure, "failure");
            return new RoutePlanResult(true, false, List.of(), 0, failure, detail);
        }
    }
}
