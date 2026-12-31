package com.bociarka.bots;

import java.util.Random;

/**
 * Ruch bota: grawitacja, chodzenie, skok. Bez zależności od sieci.
 * Bot nie czyta mapy: spada, dopóki serwer nie poprawi mu pozycji (podłoga, ściana).
 */
final class Motion {
    static final double MAX_FALL_WITHOUT_SERVER = 64;

    enum Mode { STAND, WANDER, FOLLOW }

    double x, y, z, vx, vy, vz;
    float yaw;
    boolean onGround, walking, jumped, noCorrections;
    Mode mode = Mode.STAND;
    double targetX, targetZ;
    boolean hasTarget;

    private double homeX, homeZ, anchorY;
    private boolean wantJump;
    private int wanderTicks;
    private boolean wanderPause;
    private final Random random = new Random();

    /** Spawn, teleport albo odrodzenie. */
    void reset(double px, double py, double pz) {
        x = px; y = py; z = pz;
        homeX = px; homeZ = pz; anchorY = py;
        vx = vy = vz = 0;
        onGround = false;
    }

    /** Serwer poprawił pozycję: jego fizyka wygrywa. */
    void correct(double px, double py, double pz, double serverVy, boolean serverOnGround) {
        // cofnięcie w poziomie podczas chodzenia oznacza przeszkodę
        if (walking && onGround && Math.hypot(px - x, pz - z) > 0.15) wantJump = true;
        x = px; y = py; z = pz;
        onGround = serverOnGround;
        vy = serverOnGround ? 0 : serverVy;
        anchorY = py;
        noCorrections = false;
    }

    void tick() {
        double dirX = 0, dirZ = 0;
        walking = false;
        jumped = false;
        if (mode == Mode.FOLLOW && hasTarget) {
            double dx = targetX - x, dz = targetZ - z, distance = Math.hypot(dx, dz);
            if (distance > 2) {
                dirX = dx / distance; dirZ = dz / distance; walking = true;
            }
        } else if (mode == Mode.WANDER) {
            if (--wanderTicks <= 0) {
                wanderTicks = 40 + random.nextInt(60);
                wanderPause = random.nextInt(4) == 0;
                double angle = random.nextDouble() * Math.PI * 2;
                if (Math.hypot(homeX - x, homeZ - z) > 8) angle = Math.atan2(homeZ - z, homeX - x);
                yaw = (float) Math.toDegrees(Math.atan2(-Math.cos(angle), Math.sin(angle)));
            }
            if (!wanderPause) {
                dirX = -Math.sin(Math.toRadians(yaw)); dirZ = Math.cos(Math.toRadians(yaw)); walking = true;
            }
        }
        if (walking) yaw = (float) Math.toDegrees(Math.atan2(-dirX, dirZ));

        // tarcie i przyspieszenie jak na zwykłym bloku: prędkość dochodzi do ok. 0.216 bloku/tick
        vx = vx * 0.546 + (walking ? dirX * 0.098 : 0);
        vz = vz * 0.546 + (walking ? dirZ * 0.098 : 0);
        x += vx;
        z += vz;

        if (wantJump && onGround && !noCorrections) {
            vy = 0.42;
            onGround = false;
            jumped = true;
        }
        wantJump = false;

        if (!onGround) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
            // serwer nic nie poprawia: nie spadamy w nieskończoność
            if (anchorY - y > MAX_FALL_WITHOUT_SERVER) {
                y = anchorY; vy = 0; onGround = true; noCorrections = true;
            }
        }
    }
}
