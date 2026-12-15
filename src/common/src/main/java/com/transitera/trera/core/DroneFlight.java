package com.transitera.trera.core;

import java.util.List;

/** Shared VTOL kinematics. Normal routes retain distance-based progress for existing saves. */
public final class DroneFlight {
    /** First snapshot in the destination is produced on tick 60. */
    public static final int RIFT_TICKS = 60;
    /** The last twelve ticks of ascent are spent hovering at the rift. */
    public static final int HOVER_TICKS = 12;
    public static final int LANDING_TICKS = 36;
    public static final float PARKED_SCALE = 0.28F;

    private DroneFlight() {
    }

    /** Accelerate and brake on each straight leg, with a constant-speed middle on long routes.
     * Inverting the ramp from distance avoids a second clock when traffic pauses a drone. */
    static double step(TransitRecord flight, double speedFactor) {
        int i = flight.waypointIndex();
        List<Vec3d> path = flight.waypoints();
        double length = path.get(i).distanceTo(path.get(i + 1));
        double speed = flight.baseSpeed();
        if (length < 1e-9 || speedFactor <= 0) {
            return speed * speedFactor;
        }
        double cruiseTicks = length / speed;
        double ramp = Math.min(i == 0 || i == path.size() - 2 ? 14.0 : 8.0, cruiseTicks);
        double duration = cruiseTicks + ramp;
        double d = flight.segmentProgress() * cruiseTicks;
        double t;
        if (d < ramp / 2) {
            t = Math.sqrt(2 * ramp * d);
        } else if (cruiseTicks - d < ramp / 2) {
            t = duration - Math.sqrt(2 * ramp * Math.max(0, cruiseTicks - d));
        } else {
            t = d + ramp / 2;
        }
        t += speedFactor;
        if (t >= duration - 1e-6) {
            return length * (1 - flight.segmentProgress()) + 1e-8;
        }
        double left = duration - t;
        double next = t < ramp ? t * t / (2 * ramp)
                : left < ramp ? cruiseTicks - left * left / (2 * ramp) : t - ramp / 2;
        return (next - d) * speed;
    }

    /** Expansion and heading blend near the actual assigned pad, independent of entity age. */
    public static float deployment(TransitRecord flight) {
        List<Vec3d> path = flight.waypoints();
        if (!flight.phase().isMoving() || flight.waypointIndex() >= path.size() - 1) {
            return 0;
        }
        int i = flight.waypointIndex();
        if (i != 0 && i != path.size() - 2) {
            return 1;
        }
        Vec3d pad = path.get(i == 0 ? 0 : path.size() - 1);
        double span = path.get(i).distanceTo(path.get(i + 1));
        double clearance = flight.nominalPos().distanceTo(pad);
        return (float) smooth(clearance / Math.max(0.01, Math.min(4.5, span)));
    }

    /** A rift has two separate vertical segments. No coordinate between worlds is traversed. */
    static List<Vec3d> riftPath(BlockPos3i from, int launchBay, BlockPos3i to, int landingBay) {
        Vec3d a = AirspaceRouter.bayWorldPos(from, launchBay);
        Vec3d b = AirspaceRouter.bayWorldPos(to, landingBay);
        return List.of(a, a.add(0, 6, 0), b.add(0, 6, 0), b);
    }

    /** Advances a fixed-duration crossing. Only rifts store normalized time as segment progress. */
    static boolean tickRift(TransitRecord flight, VirtualTransitEngine.TransitWorldBridge bridge) {
        int i = flight.waypointIndex();
        List<Vec3d> path = flight.waypoints();
        boolean lifting = i == 0;
        int duration = lifting ? RIFT_TICKS : LANDING_TICKS;
        int tick = (int) Math.round(flight.segmentProgress() * duration) + 1;
        Vec3d next;
        if (tick >= duration) {
            if (lifting) {
                bridge.crossRift(flight);
                flight.setPhysicalEntityLoaded(false);
            }
            flight.setWaypointIndex(lifting ? 2 : 3);
            flight.setSegmentProgress(0);
            next = path.get(flight.waypointIndex());
        } else {
            flight.setSegmentProgress((double) tick / duration);
            // Hold briefly at the apex while the rift opens.
            double t = (double) tick / (lifting ? duration - HOVER_TICKS : duration);
            next = path.get(i).lerp(path.get(i + 1), smooth(t));
        }
        flight.setNominalPos(next);
        flight.setCurrentPos(next);
        return flight.waypointIndex() == 3;
    }

    /** Remaining simulation ticks, excluding any wait for an unloaded landing pad. */
    public static int riftTicksRemaining(TransitRecord flight) {
        if (!flight.phase().isMoving() || flight.waypointIndex() >= 3) {
            return 0;
        }
        boolean lifting = flight.isRiftAscent();
        return (lifting ? LANDING_TICKS : 0) + (int) Math.round(
                (1 - flight.segmentProgress()) * (lifting ? RIFT_TICKS : LANDING_TICKS));
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * t * (10 + t * (6 * t - 15));
    }
}
