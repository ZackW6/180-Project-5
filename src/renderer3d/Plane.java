package renderer3d;

import java.awt.Color;
import java.util.List;

/**
 * An axis-aligned rectangular plane lying flat on the XZ plane at a fixed
 * height (y). Used as the ground/floor. The plane is subdivided into a grid of
 * small cells so that flat Lambertian shading produces a visible light-to-dark
 * gradient radiating from the light source.
 *
 * Being the floor, it never blocks the player, so it reports no collisions.
 */
public class Plane extends SceneObject {
    private final double width;   // extent along X
    private final double depth;   // extent along Z
    private final int divisions;  // cells per side (higher = smoother gradient, more fills)

    public Plane(double x, double y, double z, double width, double depth,
                 int divisions, int color) {
        super(x, y, z, color);
        this.width = width;
        this.depth = depth;
        this.divisions = Math.max(1, divisions);
    }

    public double getWidth() { return width; }
    public double getDepth() { return depth; }
    public int getDivisions() { return divisions; }

    @Override
    public boolean collidesWith(double px, double py, double pz) {
        return false; // the floor never collides with the player
    }

    @Override
    public double[] resolveCollision(double px, double py, double pz) {
        return new double[]{ px, py, pz };
    }

    @Override
    public double getBoundingRadius() {
        return 0.5 * Math.sqrt(width * width + depth * depth);
    }

    @Override
    public double getVolume() { return 0; }

    @Override
    public double getSurfaceArea() { return width * depth; }

    @Override
    public String getTypeName() { return "Plane"; }

    @Override
    protected void collectPolygons(RenderContext ctx, List<RenderContext.Poly> out) {
        Color color = new Color(getColor());
        double halfW = width / 2.0;
        double halfD = depth / 2.0;
        double cw = width / divisions;   // cell width
        double cd = depth / divisions;   // cell depth

        // A point one unit BELOW the plane (in local space, then mapped to
        // world) so bakeFace auto-orients each cell's normal to point +Y.
        double[] below = localToWorld(0, -1.0, 0);

        // Bake every cell once. Build cells in this plane's LOCAL space (a flat
        // grid at local y=0 centered on the origin) and map corners through
        // localToWorld, so the plane works both as a top-level floor and as a
        // sidewalk embedded in a Group.
        for (int i = 0; i < divisions; i++) {
            double z0 = -halfD + i * cd;
            double z1 = z0 + cd;
            for (int j = 0; j < divisions; j++) {
                double x0 = -halfW + j * cw;
                double x1 = x0 + cw;
                double[][] cell = new double[][]{
                    localToWorld(x0, 0, z0), localToWorld(x1, 0, z0),
                    localToWorld(x1, 0, z1), localToWorld(x0, 0, z1)
                };
                out.add(ctx.bakeFace(color, cell, below[0], below[1], below[2]));
            }
        }
    }

    @Override
    public String toString() {
        return String.format("Plane at (%.1f,%.1f,%.1f) %.1fx%.1f y=%.1f",
                x, y, z, width, depth, y);
    }
}
