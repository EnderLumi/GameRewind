package dev.gamerewind.replay;

/**
 * The body of the player you look through, for F5 (0.9.3, client: in third person "die Beine bewegen sich nicht
 * richtig und der Kopf und Körper sind auch nicht in die richtige Richtung gedreht").
 * <p>
 * In a player view the replay moves that body to where the camera is every tick ({@link CameraViews}); Minecraft's
 * own animation of another player still follows its own gliding towards the server's positions, so it computed the
 * leg swing from a movement that never happened (often backwards) and turned the body to that movement. Here the
 * animation is computed from the poses the camera really shows, the way Minecraft computes it for a player that
 * moves itself ({@code LivingEntity.tick}/{@code tickMovement}): leg swing from the distance walked (×4, at most 1,
 * eased by 0.4 per tick), the body turning towards the walking direction (or the head while swinging) by 0.3 per
 * tick and never more than 75° from the head. {@code ticks} is the share of a game tick this step stands for
 * (the speed in slow motion, else 1). Minecraft-independent, tested.
 */
final class BodyAnimation {
    private boolean started;
    private double x, z;
    float lastBodyYaw, bodyYaw;
    float lastHeadYaw, headYaw;
    float lastPitch, pitch;
    float lastLimbSpeed, limbSpeed, limbProgress;

    /** Starts anew (after a jump or a new view): no leg swing from the distance jumped. */
    void reset() {
        started = false;
    }

    boolean started() {
        return started;
    }

    /** Paused: the body stands as it is (nothing to interpolate). */
    void hold() {
        lastBodyYaw = bodyYaw;
        lastHeadYaw = headYaw;
        lastPitch = pitch;
        lastLimbSpeed = limbSpeed;
    }

    /**
     * One step to the pose {@code x/z} (blocks), head {@code yaw} (degrees, continuous), {@code pitch};
     * {@code swinging}: the arm swings (the body turns with the head); {@code ticks}: share of a game tick.
     */
    void step(double x, double z, float yaw, float pitch, boolean swinging, double ticks) {
        if (!started) {
            started = true;
            this.x = x;
            this.z = z;
            lastBodyYaw = bodyYaw = yaw;
            lastHeadYaw = headYaw = yaw;
            lastPitch = this.pitch = pitch;
            lastLimbSpeed = limbSpeed = 0;
            return;
        }
        double t = ticks <= 0 ? 1 : ticks;
        double dx = x - this.x, dz = z - this.z;
        this.x = x;
        this.z = z;
        lastBodyYaw = bodyYaw;
        lastHeadYaw = headYaw;
        lastPitch = this.pitch;
        lastLimbSpeed = limbSpeed;
        headYaw = yaw;
        this.pitch = pitch;

        // legs: LivingEntity.tickMovement – speed from the distance per tick
        double perTick = Math.sqrt(dx * dx + dz * dz) / t;
        float target = (float) Math.min(1.0, perTick * 4.0);
        limbSpeed += (target - limbSpeed) * ease(0.4, t);
        limbProgress += (float) (limbSpeed * t);

        // body: LivingEntity.tick – towards the walking direction, or the head while swinging
        float towards = bodyYaw;
        if (perTick * perTick > 0.0025000002) towards = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
        if (swinging) towards = yaw;
        bodyYaw += wrap(towards - bodyYaw) * ease(0.3, t);
        float off = wrap(yaw - bodyYaw);
        if (off < -75.0F) off = -75.0F;
        if (off >= 75.0F) off = 75.0F;
        bodyYaw = yaw - off;
        if (off * off > 2500.0F) bodyYaw += off * 0.2F * (float) Math.min(1.0, t);
        // keep the body next to the head's numbers (both are interpolated without wrapping)
        bodyYaw = yaw - wrap(yaw - bodyYaw);
        lastBodyYaw = bodyYaw - wrap(bodyYaw - lastBodyYaw);
    }

    /** The share of {@code perTick} that a step of {@code ticks} game ticks moves. */
    static float ease(double perTick, double ticks) {
        if (ticks >= 1) return (float) perTick;
        return (float) (1.0 - Math.pow(1.0 - perTick, ticks));
    }

    static float wrap(float degrees) {
        float d = degrees % 360.0F;
        if (d >= 180.0F) d -= 360.0F;
        if (d < -180.0F) d += 360.0F;
        return d;
    }
}
