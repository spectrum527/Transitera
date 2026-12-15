package com.transitera.trera.core;

/** Client-side per-drone animation. A render model is shared, so it must not own rotor phase. */
public final class DroneAnimation {
    private boolean initialized;
    private float previousExtension;
    private float extension;
    private float previousPitch;
    private float pitch;
    private float rpm;
    private float rotorTime;
    private double previousSpeed;

    /** Integrates a continuous rotor phase and damped fore-aft tilt once per client tick. */
    public void tick(float deployment, double horizontalSpeed, boolean heavy) {
        previousExtension = initialized ? extension : deployment;
        extension = deployment;
        previousPitch = pitch;
        double acceleration = initialized ? horizontalSpeed - previousSpeed : 0;
        double lean = Math.max(-5, Math.min(10, horizontalSpeed * 7 + acceleration * 40));
        pitch += (float) ((-lean * (heavy ? 0.7 : 1) * deployment - pitch) * 0.35);
        previousSpeed = horizontalSpeed;
        rotorTime += rpm;
        float throttle = (float) Math.sqrt(deployment);
        rpm += (throttle - rpm) * 0.55F;
        initialized = true;
    }

    /** Interpolates from the exact roof transform and rotates along the shortest arc. */
    public Pose pose(float partialTick, float heading, boolean heavy) {
        float progress = previousExtension + (extension - previousExtension) * partialTick;
        float turn = 180.0F - heading;
        turn -= 360.0F * (float) Math.floor((turn + 180.0F) / 360.0F);
        float scale = DroneFlight.PARKED_SCALE + (1.0F - DroneFlight.PARKED_SCALE) * progress;
        return new Pose(scale * (heavy ? 1.15F : 1.0F), -0.05F * (1 - progress),
                turn * progress, previousPitch + (pitch - previousPitch) * partialTick,
                rotorTime + partialTick * rpm);
    }

    /** Render transform relative to the bottom of the airborne entity. */
    public record Pose(float scale, float lift, float turn, float pitch, float rotorTime) {
    }
}
