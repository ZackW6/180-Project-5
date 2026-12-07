package renderer3d;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * An ellipsoid (axis-aligned in local space) defined by its center position and
 * its three semi-axes (radii) along X, Y and Z. A {@link Sphere} is simply an
 * Ellipsoid whose three semi-axes are equal.
 *
 * The surface in local space satisfies (lx/rx)^2 + (ly/ry)^2 + (lz/rz)^2 = 1.
 */
public class Ellipsoid extends SceneObject {
    // Semi-axis lengths
    protected double rx, ry, rz;

    public Ellipsoid(double x, double y, double z, double rx, double ry, double rz, int color) {
        super(x, y, z, color);
        this.rx = rx;
        this.ry = ry;
        this.rz = rz;
    }

    public double getRadiusX() { return rx; }
    public double getRadiusY() { return ry; }
    public double getRadiusZ() { return rz; }

    @Override
    public boolean collidesWith(double px, double py, double pz) {
        double dx = px - x, dy = py - y, dz = pz - z;
        return (dx * dx) / (rx * rx) + (dy * dy) / (ry * ry) + (dz * dz) / (rz * rz) <= 1.0;
    }

    /**
     * Eject the player onto the ellipsoid surface at their eye height. Because
     * movement is locked to the XZ plane, we take the horizontal cross-section
     * of the ellipsoid at the player's local Y and push the XZ offset out to
     * that ellipse's boundary (with a small margin). This is the general form
     * of the behavior that made sphere collisions feel correct.
     */
    @Override
    public double[] resolveCollision(double px, double py, double pz) {
        if (!collidesWith(px, py, pz)) {
            return new double[]{ px, py, pz };
        }
        double dy = py - y;

        // Semi-axes of the horizontal ellipse slice at the player's height.
        double t = 1.0 - (dy * dy) / (ry * ry);
        if (t <= 0.0) {
            // Player is above/below the ellipsoid vertically; nothing to push horizontally.
            return new double[]{ px, py, pz };
        }
        double sliceRx = rx * Math.sqrt(t);
        double sliceRz = rz * Math.sqrt(t);

        double dx = px - x, dz = pz - z;
        double ang = Math.atan2(dz / sliceRz, dx / sliceRx);
        double margin = 1.05;
        double nx = x + Math.cos(ang) * sliceRx * margin;
        double nz = z + Math.sin(ang) * sliceRz * margin;
        return new double[]{ nx, py, nz };
    }

    @Override
    public double getBoundingRadius() {
        return Math.max(rx, Math.max(ry, rz));
    }

    @Override
    public double getVolume() {
        return (4.0 / 3.0) * Math.PI * rx * ry * rz;
    }

    @Override
    public double getSurfaceArea() {
        // Knud Thomsen's approximation for an ellipsoid's surface area.
        double p = 1.6075;
        return 4 * Math.PI * Math.pow(
                (Math.pow(rx * ry, p) + Math.pow(rx * rz, p) + Math.pow(ry * rz, p)) / 3.0,
                1.0 / p);
    }

    @Override
    public String getTypeName() {
        return "Ellipsoid";
    }

    @Override
    public void render(Graphics2D g2, RenderContext ctx) {
        double[][] segs = getWireframe(6, 8);
        Color color = new Color(getColor());
        for (double[] seg : segs) {
            double[] w1 = localToWorld(seg[0], seg[1], seg[2]);
            double[] w2 = localToWorld(seg[3], seg[4], seg[5]);
            ctx.drawWorldLine(g2, w1[0], w1[1], w1[2], w2[0], w2[1], w2[2], color);
        }
    }

    /**
     * Generate wireframe edges (latitude/longitude lines) for the ellipsoid
     * in local space. Each segment is {x1,y1,z1, x2,y2,z2}.
     */
    public double[][] getWireframe(int latLines, int lonLines) {
        List<double[]> segments = new ArrayList<>();
        // Latitude circles
        for (int i = 1; i < latLines; i++) {
            double phi = Math.PI * i / latLines;
            double rrX = rx * Math.sin(phi);
            double rrZ = rz * Math.sin(phi);
            double yy = ry * Math.cos(phi);
            int steps = 16;
            for (int j = 0; j < steps; j++) {
                double th1 = 2 * Math.PI * j / steps;
                double th2 = 2 * Math.PI * (j + 1) / steps;
                segments.add(new double[]{
                    rrX * Math.cos(th1), yy, rrZ * Math.sin(th1),
                    rrX * Math.cos(th2), yy, rrZ * Math.sin(th2)
                });
            }
        }
        // Longitude circles
        for (int i = 0; i < lonLines; i++) {
            double theta = 2 * Math.PI * i / lonLines;
            int steps = 16;
            for (int j = 0; j < steps; j++) {
                double phi1 = Math.PI * j / steps;
                double phi2 = Math.PI * (j + 1) / steps;
                segments.add(new double[]{
                    rx * Math.sin(phi1) * Math.cos(theta), ry * Math.cos(phi1), rz * Math.sin(phi1) * Math.sin(theta),
                    rx * Math.sin(phi2) * Math.cos(theta), ry * Math.cos(phi2), rz * Math.sin(phi2) * Math.sin(theta)
                });
            }
        }
        return segments.toArray(new double[0][]);
    }

    @Override
    public String toString() {
        return String.format("%s at (%.1f,%.1f,%.1f) r=(%.2f,%.2f,%.2f)",
                getTypeName(), x, y, z, rx, ry, rz);
    }
}
