package com.transitera.trera.api.routing;

import com.transitera.trera.core.BlockPos3i;

import java.util.Locale;
import java.util.Objects;

/**
 * Axis-aligned restricted airspace volume registered in {@link RoutePlannerRegistry}.
 *
 * <p>When a drone flight corridor horizontally intersects a matching no-fly zone,
 * {@link com.transitera.trera.core.AirspaceRouter} elevates the cruise altitude above
 * {@link #requiredMinObstacleY()} so drones pass cleanly overhead (clamped below dimension
 * ceilings when applicable).
 *
 * @param zoneId          canonical lowercase zone identifier
 * @param dimensionId     target dimension resource key, or {@code "*"} for all dimensions
 * @param minX            inclusive minimum block X
 * @param minY            inclusive minimum block Y
 * @param minZ            inclusive minimum block Z
 * @param maxX            inclusive maximum block X
 * @param maxY            inclusive maximum block Y
 * @param maxZ            inclusive maximum block Z
 * @param clearanceMargin extra vertical clearance blocks above {@code maxY} ({@code >= 0})
 */
public record AirspaceNoFlyZone(
        String zoneId,
        String dimensionId,
        int minX,
        int minY,
        int minZ,
        int maxX,
        int maxY,
        int maxZ,
        int clearanceMargin
) {

    /** Wildcard dimension ID applying a no-fly zone across all dimensions. */
    public static final String ALL_DIMENSIONS = "*";

    /** Default vertical margin added on top of {@code maxY} when raising obstacle clearance. */
    public static final int DEFAULT_CLEARANCE_MARGIN = 4;

    public AirspaceNoFlyZone {
        Objects.requireNonNull(zoneId, "zoneId");
        zoneId = zoneId.trim().toLowerCase(Locale.ROOT);
        if (zoneId.isEmpty()) {
            throw new IllegalArgumentException("zoneId must not be blank");
        }
        dimensionId = dimensionId == null || dimensionId.isBlank()
                ? ALL_DIMENSIONS
                : dimensionId.trim();
        int loX = Math.min(minX, maxX);
        int hiX = Math.max(minX, maxX);
        int loY = Math.min(minY, maxY);
        int hiY = Math.max(minY, maxY);
        int loZ = Math.min(minZ, maxZ);
        int hiZ = Math.max(minZ, maxZ);
        minX = loX;
        maxX = hiX;
        minY = loY;
        maxY = hiY;
        minZ = loZ;
        maxZ = hiZ;
        clearanceMargin = Math.max(0, clearanceMargin);
    }

    /** Convenience constructor using {@link #DEFAULT_CLEARANCE_MARGIN}. */
    public AirspaceNoFlyZone(
            String zoneId,
            String dimensionId,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ
    ) {
        this(zoneId, dimensionId, minX, minY, minZ, maxX, maxY, maxZ, DEFAULT_CLEARANCE_MARGIN);
    }

    /** Returns {@code true} if this no-fly zone applies to {@code dim}. */
    public boolean appliesToDimension(String dim) {
        if (ALL_DIMENSIONS.equals(dimensionId)) {
            return true;
        }
        return dim != null && dimensionId.equals(dim.trim());
    }

    /**
     * Returns the effective obstacle Y ceiling contributed by this no-fly zone
     * ({@code maxY + clearanceMargin}).
     *
     * @return effective obstacle Y for cruise altitude elevation
     */
    public int requiredMinObstacleY() {
        return maxY + clearanceMargin;
    }

    /** Returns {@code true} if block coordinate {@code pos} lies inside this 3D AABB. */
    public boolean contains(BlockPos3i pos) {
        Objects.requireNonNull(pos, "pos");
        return pos.x() >= minX && pos.x() <= maxX
                && pos.y() >= minY && pos.y() <= maxY
                && pos.z() >= minZ && pos.z() <= maxZ;
    }

    /**
     * Tests exact 2D XZ intersection between the horizontal line segment from {@code origin}
     * center to {@code target} center and this zone's horizontal footprint
     * {@code [minX, maxX + 1] x [minZ, maxZ + 1]} via Liang-Barsky clipping.
     *
     * @param origin origin station position
     * @param target target station position
     * @return {@code true} if the horizontal flight corridor crosses or touches this zone
     */
    public boolean intersectsHorizontalSegment(BlockPos3i origin, BlockPos3i target) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(target, "target");

        double x0 = origin.x() + 0.5;
        double z0 = origin.z() + 0.5;
        double x1 = target.x() + 0.5;
        double z1 = target.z() + 0.5;

        double dx = x1 - x0;
        double dz = z1 - z0;

        double boxMinX = minX;
        double boxMaxX = maxX + 1.0;
        double boxMinZ = minZ;
        double boxMaxZ = maxZ + 1.0;

        double tMin = 0.0;
        double tMax = 1.0;

        double[] p = {-dx, dx, -dz, dz};
        double[] q = {x0 - boxMinX, boxMaxX - x0, z0 - boxMinZ, boxMaxZ - z0};

        for (int i = 0; i < 4; i++) {
            if (Math.abs(p[i]) < 1e-12) {
                if (q[i] < 0.0) {
                    return false;
                }
            } else {
                double t = q[i] / p[i];
                if (p[i] < 0.0) {
                    if (t > tMax) {
                        return false;
                    }
                    if (t > tMin) {
                        tMin = t;
                    }
                } else {
                    if (t < tMin) {
                        return false;
                    }
                    if (t < tMax) {
                        tMax = t;
                    }
                }
            }
        }
        return tMin <= tMax;
    }
}
