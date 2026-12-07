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

        // Bake every cell once. The floor is static and the light is static,
        // so each cell's distance-based brightness is computed a single time
        // (SceneObject.getPolys caches the result).
        for (int i = 0; i < divisions; i++) {
            double z0 = z - halfD + i * cd;
            double z1 = z0 + cd;
            for (int j = 0; j < divisions; j++) {
                double x0 = x - halfW + j * cw;
                double x1 = x0 + cw;
                // All vertices share the plane's height y.
                double[][] cell = new double[][]{
                    { x0, y, z0 }, { x1, y, z0 },
                    { x1, y, z1 }, { x0, y, z1 }
                };
                // Pass a center just BELOW the plane so the auto-oriented
                // normal points up (+Y), the floor's visible face.
                double cxf = (x0 + x1) / 2.0;
                double czf = (z0 + z1) / 2.0;
                out.add(ctx.bakeFace(color, cell, cxf, y - 1.0, czf));
            }
        }
    }

    @Override
    public String toString() {
        return String.format("Plane at (%.1f,%.1f,%.1f) %.1fx%.1f y=%.1f",
                x, y, z, width, depth, y);
    }
}
