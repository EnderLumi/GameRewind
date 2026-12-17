package dev.gamerewind.replay;

/**
 * Screen ↔ world math for clicking on players in the replay (spec 8.5), without OpenGL: the same camera
 * Minecraft 1.8.9 sets up (perspective with the vertical field of view, yaw/pitch in Minecraft's convention:
 * yaw 0 looks to +Z, yaw 90 to −X, pitch 90 looks down). Minecraft-independent so it can be tested.
 */
public final class PickMath {
    private final double ex, ey, ez;          // eye position
    private final double fx, fy, fz;          // forward
    private final double rx, ry, rz;          // right
    private final double ux, uy, uz;          // up
    private final double tanHalfY;
    private final double aspect;

    /**
     * @param eye      camera position (eyes)
     * @param yaw      degrees, Minecraft convention
     * @param pitch    degrees, positive = down
     * @param fovY     vertical field of view in degrees (what Minecraft passes to gluPerspective)
     * @param aspect   window width / height
     */
    public PickMath(double[] eye, float yaw, float pitch, double fovY, double aspect) {
        this.ex = eye[0];
        this.ey = eye[1];
        this.ez = eye[2];
        double yr = Math.toRadians(yaw), pr = Math.toRadians(pitch);
        double cp = Math.cos(pr);
        fx = -Math.sin(yr) * cp;
        fy = -Math.sin(pr);
        fz = Math.cos(yr) * cp;
        rx = -Math.cos(yr);
        ry = 0;
        rz = -Math.sin(yr);
        // up = right × forward
        ux = ry * fz - rz * fy;
        uy = rz * fx - rx * fz;
        uz = rx * fy - ry * fx;
        this.tanHalfY = Math.tan(Math.toRadians(fovY) / 2);
        this.aspect = aspect;
    }

    /**
     * Direction of the ray through a screen point; {@code sx, sy} in 0..1 from the top-left corner.
     */
    public double[] ray(double sx, double sy) {
        double nx = (sx * 2 - 1) * tanHalfY * aspect;
        double ny = (1 - sy * 2) * tanHalfY;
        double dx = fx + rx * nx + ux * ny;
        double dy = fy + ry * nx + uy * ny;
        double dz = fz + rz * nx + uz * ny;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return new double[] {dx / len, dy / len, dz / len};
    }

    public double[] eye() {
        return new double[] {ex, ey, ez};
    }

    /**
     * Distance along the ray from the eyes to the box {@code [min, max]}, or −1 if the ray misses it (slab test).
     */
    public double hit(double[] dir, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double tMin = 0, tMax = Double.MAX_VALUE;
        double[] o = {ex, ey, ez};
        double[] lo = {minX, minY, minZ};
        double[] hi = {maxX, maxY, maxZ};
        for (int a = 0; a < 3; a++) {
            if (Math.abs(dir[a]) < 1e-12) {
                if (o[a] < lo[a] || o[a] > hi[a]) return -1;
                continue;
            }
            double t1 = (lo[a] - o[a]) / dir[a];
            double t2 = (hi[a] - o[a]) / dir[a];
            if (t1 > t2) {
                double t = t1;
                t1 = t2;
                t2 = t;
            }
            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMin > tMax) return -1;
        }
        return tMin;
    }

    /**
     * Screen position (0..1 from the top-left) of a world point, or null if it is behind the camera.
     */
    public double[] project(double x, double y, double z) {
        double px = x - ex, py = y - ey, pz = z - ez;
        double depth = px * fx + py * fy + pz * fz;
        if (depth < 0.05) return null;
        double cx = px * rx + py * ry + pz * rz;
        double cy = px * ux + py * uy + pz * uz;
        double nx = cx / (depth * tanHalfY * aspect);
        double ny = cy / (depth * tanHalfY);
        return new double[] {(nx + 1) / 2, (1 - ny) / 2};
    }
}
