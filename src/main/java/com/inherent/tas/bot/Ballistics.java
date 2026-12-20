package com.inherent.tas.bot;

import net.minecraft.util.math.Vec3d;

/** Flight of a thrown ender pearl (speed 1.5, drag 0.99, gravity 0.03 per tick). */
public final class Ballistics {
    private Ballistics() {}

    public static final double SPEED = 1.5;
    public static final double GRAVITY = 0.03;
    public static final double DRAG = 0.99;

    /**
     * Finds the throwing angles to hit a target point.
     *
     * @return {yaw, pitch, flightTicks, missDistance}; missDistance is large when the target is out of range
     */
    public static double[] solve(Vec3d from, Vec3d target) {
        double dx = target.x - from.x;
        double dz = target.z - from.z;
        double hd = Math.sqrt(dx * dx + dz * dz);
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));

        double bestMiss = 1e9;
        double bestPitch = 0;
        int bestT = 0;
        for (double pitch = -85; pitch <= 45; pitch += 0.25) {
            double rad = Math.toRadians(pitch);
            double vh = SPEED * Math.cos(rad);
            double vy = -SPEED * Math.sin(rad);
            double h = 0;
            double y = from.y;
            for (int t = 1; t <= 300; t++) {
                double prevH = h;
                double prevY = y;
                h += vh;
                y += vy;
                vh *= DRAG;
                vy = vy * DRAG - GRAVITY;
                if (h >= hd) {
                    double frac = (hd - prevH) / Math.max(1e-9, h - prevH);
                    double yAt = prevY + (y - prevY) * frac;
                    double miss = Math.abs(yAt - target.y);
                    if (miss < bestMiss) {
                        bestMiss = miss;
                        bestPitch = pitch;
                        bestT = t;
                    }
                    break;
                }
                if (vh < 0.01) break;
            }
        }
        return new double[]{yaw, bestPitch, bestT, bestMiss};
    }
}
