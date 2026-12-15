package com.transitera.trera.api.network;

import com.transitera.trera.core.DroneFlight;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.TransitPhase;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.Vec3d;
import com.transitera.trera.core.VehicleKind;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable telemetry snapshot of an active transit returned by {@link LogisticsNetworkApi},
 * including remaining polyline distance and estimated remaining travel ticks (ETA).
 *
 * @param transitId               unique transit identifier
 * @param dimensionId             dimension resource key
 * @param vehicleId               canonical lowercase vehicle ID
 * @param vehicleKind             built-in {@link VehicleKind} (nullable for custom addon vehicles)
 * @param originPos               origin station block position
 * @param targetPos               target station block position
 * @param phase                   current transit lifecycle phase
 * @param currentPos              simulated world-space position
 * @param baseSpeed               configured cruise speed in blocks/tick
 * @param remainingDistance       remaining 3D polyline distance along active leg in blocks ({@code >= 0})
 * @param estimatedTicksRemaining estimated remaining ticks to complete active leg ({@code >= 0})
 * @param autoReturn              {@code true} if auto-return is enabled
 * @param physicalEntityLoaded    {@code true} if a physical entity is currently materialized
 * @param ticksWaiting            consecutive ticks waiting or yielding
 */
public record TransitStatusView(
        UUID transitId,
        String dimensionId,
        String vehicleId,
        VehicleKind vehicleKind,
        BlockPos3i originPos,
        BlockPos3i targetPos,
        TransitPhase phase,
        Vec3d currentPos,
        double baseSpeed,
        double remainingDistance,
        int estimatedTicksRemaining,
        boolean autoReturn,
        boolean physicalEntityLoaded,
        int ticksWaiting
) {

    public TransitStatusView {
        Objects.requireNonNull(transitId, "transitId");
        Objects.requireNonNull(dimensionId, "dimensionId");
        dimensionId = dimensionId.trim();
        if (dimensionId.isEmpty()) {
            throw new IllegalArgumentException("dimensionId must not be blank");
        }
        Objects.requireNonNull(vehicleId, "vehicleId");
        vehicleId = vehicleId.trim().toLowerCase(Locale.ROOT);
        if (vehicleId.isEmpty()) {
            throw new IllegalArgumentException("vehicleId must not be blank");
        }
        Objects.requireNonNull(originPos, "originPos");
        Objects.requireNonNull(targetPos, "targetPos");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(currentPos, "currentPos");
        if (!Double.isFinite(baseSpeed) || baseSpeed <= 0.0) {
            throw new IllegalArgumentException("baseSpeed must be finite and > 0, got " + baseSpeed);
        }
        remainingDistance = (!Double.isFinite(remainingDistance) || remainingDistance < 0.0)
                ? 0.0
                : remainingDistance;
        estimatedTicksRemaining = Math.max(0, estimatedTicksRemaining);
        ticksWaiting = Math.max(0, ticksWaiting);
    }

    /**
     * Builds a {@link TransitStatusView} directly from a live {@link TransitRecord}, computing
     * remaining polyline distance and ETA ticks along the active leg.
     */
    public static TransitStatusView fromTransitRecord(String dimensionId, TransitRecord record) {
        Objects.requireNonNull(record, "record");
        double remaining = computeRemainingDistance(record);
        int etaTicks = (record.phase().isMoving() && remaining > 1e-9)
                ? Math.max(1, (int) Math.ceil(remaining / record.baseSpeed()))
                : 0;
        if (record.isRift()) {
            etaTicks = DroneFlight.riftTicksRemaining(record);
            if (record.isRiftAscent()) {
                dimensionId = record.riftDeparture();
            }
        }
        return new TransitStatusView(
                record.id(),
                dimensionId,
                record.vehicleId(),
                record.vehicleKind(),
                record.originPos(),
                record.targetPos(),
                record.phase(),
                record.currentPos(),
                record.baseSpeed(),
                remaining,
                etaTicks,
                record.autoReturn(),
                record.physicalEntityLoaded(),
                record.ticksWaiting()
        );
    }

    /**
     * Computes the remaining 3D polyline distance along {@code record}'s current leg.
     */
    public static double computeRemainingDistance(TransitRecord record) {
        Objects.requireNonNull(record, "record");
        if (!record.phase().isMoving()) {
            return 0.0;
        }
        List<Vec3d> waypoints = record.waypoints();
        int idx = record.waypointIndex();
        if (waypoints.size() < 2 || idx >= waypoints.size() - 1) {
            return 0.0;
        }
        if (record.isRift()) {
            return record.isRiftAscent()
                    ? record.currentPos().distanceTo(waypoints.get(1)) + waypoints.get(2).distanceTo(waypoints.get(3))
                    : record.currentPos().distanceTo(waypoints.get(3));
        }
        double total = 0.0;
        double clampedProgress = Math.max(0.0, Math.min(1.0, record.segmentProgress()));
        total += waypoints.get(idx).distanceTo(waypoints.get(idx + 1)) * (1.0 - clampedProgress);
        for (int i = idx + 1; i < waypoints.size() - 1; i++) {
            total += waypoints.get(i).distanceTo(waypoints.get(i + 1));
        }
        return Math.max(0.0, total);
    }
}
