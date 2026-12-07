package renderer3d;

import java.awt.*;
import java.util.List;

/**
 * A square-based pyramid defined by center, base half-width, and height.
 * The apex is directly above the center of the base.
 */
public class Pyramid extends SceneObject {
    private final double baseHalf; // half-width of the square base
    private final double height;   // height from base to apex

    public Pyramid(double x, double y, double z, double baseHalf, double height, int color) {
        super(x, y, z, color);
        this.baseHalf = baseHalf;
        this.height = height;
    }

    public double getBaseHalf() { return baseHalf; }
    public double getHeight() { return height; }

    @Override
    public boolean collidesWith(double px, double py, double pz) {
        // Transform point into local space (relative to the WORLD center so a
        // pyramid nested inside a Group collides correctly).
        double[] wc = worldCenter();
        double[] local = inverseRotatePoint(px - wc[0], py - wc[1], pz - wc[2]);
        double lx = local[0], ly = local[1], lz = local[2];

        // Pyramid is centered at origin with base at y=-height/2, apex at y=+height/2
        double minY = -height / 2;
        double maxY = height / 2;

        if (ly < minY || ly > maxY) return false;

        // At a given y, the cross-section is a square that shrinks linearly
        double t = (ly - minY) / height; // 0 at base, 1 at apex
        double halfAtY = baseHalf * (1.0 - t);
        return Math.abs(lx) <= halfAtY && Math.abs(lz) <= halfAtY;
    }

    @Override
    public double getBoundingRadius() {
        // Distance from center to apex or corner of base
        double cornerDist = Math.sqrt(baseHalf * baseHalf + baseHalf * baseHalf);
        return Math.max(height / 2, Math.sqrt(cornerDist * cornerDist + (height / 2) * (height / 2)));
    }

    @Override
    public double getVolume() {
        double baseSide = baseHalf * 2;
        return (baseSide * baseSide * height) / 3.0;
    }

    @Override
    public double getSurfaceArea() {
        double baseSide = baseHalf * 2;
        double baseArea = baseSide * baseSide;
        // Slant height of each triangular face
        double slant = Math.sqrt(height * height + baseHalf * baseHalf);
        double triArea = 0.5 * baseSide * slant;
        return baseArea + 4 * triArea;
    }

    @Override
    public String getTypeName() {
        return "Pyramid";
    }

    @Override
    protected void collectPolygons(RenderContext ctx, List<RenderContext.Poly> out) {
        // Bake each face (1 quad base + 4 triangles) once; the global pass rasterizes.
        double[][] verts = getVertices();          // world space (parent-aware)
        Color color = new Color(getColor());
        double[] wc = worldCenter();               // world center for normal orientation
        for (int[] face : getFaces()) {
            double[][] poly = new double[face.length][3];
            for (int i = 0; i < face.length; i++) poly[i] = verts[face[i]];
            out.add(ctx.bakeFace(color, poly, wc[0], wc[1], wc[2]));
        }
    }

    /**
     * Returns the 5 vertices of the pyramid in world space.
     * Order: 0=base0, 1=base1, 2=base2, 3=base3, 4=apex
     */
    public double[][] getVertices() {
        double bY = -height / 2;
        double topY = height / 2;
        double[][] localVerts = {
            {-baseHalf, bY, -baseHalf},
            { baseHalf, bY, -baseHalf},
            { baseHalf, bY,  baseHalf},
            {-baseHalf, bY,  baseHalf},
            { 0,        topY, 0}
        };
        double[][] world = new double[5][3];
        for (int i = 0; i < 5; i++) {
            world[i] = localToWorld(localVerts[i][0], localVerts[i][1], localVerts[i][2]);
        }
        return world;
    }

    /**
     * Returns edge index pairs for the 8 edges.
     */
    public int[][] getEdges() {
        return new int[][]{
            {0,1},{1,2},{2,3},{3,0}, // base
            {0,4},{1,4},{2,4},{3,4}  // to apex
        };
    }

    /**
     * Returns face index tuples: 1 quad (base) + 4 triangles (sides).
     */
    public int[][] getFaces() {
        return new int[][]{
            {0,1,2,3}, // base
            {0,1,4},   // front
            {1,2,4},   // right
            {2,3,4},   // back
            {3,0,4}    // left
        };
    }

    @Override
    public String toString() {
        return String.format("Pyramid at (%.1f,%.1f,%.1f) base=%.2f height=%.2f",
                x, y, z, baseHalf * 2, height);
    }
}
