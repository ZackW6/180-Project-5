package renderer3d;

import java.awt.*;
import java.util.List;

/**
 * A rectangular prism (cuboid) axis-aligned in local space, defined by its
 * center position and half-extents along each axis. A {@link Cube} is simply
 * a Box whose three half-extents are equal.
 *
 * The eight local-space corners are (±hx, ±hy, ±hz), then transformed to
 * world space by the object's rotation and position.
 */
public class Box extends SceneObject {
    // Half-extents along the local X, Y, Z axes
    protected double hx, hy, hz;

    public Box(double x, double y, double z, double hx, double hy, double hz, int color) {
        super(x, y, z, color);
        this.hx = hx;
        this.hy = hy;
        this.hz = hz;
    }

    public double getHalfX() { return hx; }
    public double getHalfY() { return hy; }
    public double getHalfZ() { return hz; }

    /** Full side lengths. */
    public double getWidthX()  { return hx * 2; }
    public double getHeightY() { return hy * 2; }
    public double getDepthZ()  { return hz * 2; }

    @Override
    public boolean collidesWith(double px, double py, double pz) {
        // Measure the offset from this box's WORLD center so a box nested inside
        // a Group still collides correctly. For a top-level box worldCenter()
        // equals (x,y,z), so behavior (including its own rotation) is unchanged.
        double[] wc = worldCenter();
        double[] local = inverseRotatePoint(px - wc[0], py - wc[1], pz - wc[2]);
        return Math.abs(local[0]) <= hx &&
               Math.abs(local[1]) <= hy &&
               Math.abs(local[2]) <= hz;
    }

    /**
     * Push the player out through the nearest vertical face (smallest
     * penetration on the local X or Z axis). This keeps the player at eye
     * height and stops just outside the wall instead of teleporting to the
     * far corner the way a bounding-radius push would.
     */
    @Override
    public double[] resolveCollision(double px, double py, double pz) {
        if (!collidesWith(px, py, pz)) {
            return new double[]{ px, py, pz };
        }
        double[] wc = worldCenter();
        double[] local = inverseRotatePoint(px - wc[0], py - wc[1], pz - wc[2]);

        // Penetration depth into each of the four side faces.
        double penX = hx - Math.abs(local[0]);
        double penZ = hz - Math.abs(local[2]);

        // Eject along whichever axis is least penetrated.
        double margin = 0.05;
        if (penX <= penZ) {
            local[0] = (local[0] >= 0 ? 1 : -1) * (hx + margin);
        } else {
            local[2] = (local[2] >= 0 ? 1 : -1) * (hz + margin);
        }

        double[] worldOff = rotatePoint(local[0], local[1], local[2]);
        // Keep the player's eye height fixed (movement is locked to the XZ plane).
        return new double[]{ wc[0] + worldOff[0], py, wc[2] + worldOff[2] };
    }

    @Override
    public double getBoundingRadius() {
        return Math.sqrt(hx * hx + hy * hy + hz * hz);
    }

    @Override
    public double getVolume() {
        return (2 * hx) * (2 * hy) * (2 * hz);
    }

    @Override
    public double getSurfaceArea() {
        double w = 2 * hx, h = 2 * hy, d = 2 * hz;
        return 2 * (w * h + w * d + h * d);
    }

    @Override
    public String getTypeName() {
        return "Box";
    }

    @Override
    protected void collectPolygons(RenderContext ctx, List<RenderContext.Poly> out) {
        // Bake each of the 6 quad faces once; the global pass rasterizes them.
        double[][] verts = getVertices();          // world space (parent-aware)
        Color color = new Color(getColor());
        double[] wc = worldCenter();               // world center for normal orientation
        for (int[] face : getFaces()) {
            double[][] quad = { verts[face[0]], verts[face[1]], verts[face[2]], verts[face[3]] };
            out.add(ctx.bakeFace(color, quad, wc[0], wc[1], wc[2]));
        }
    }

    /**
     * Returns the 8 vertices of the box in world space.
     */
    public double[][] getVertices() {
        double[][] localVerts = {
            {-hx, -hy, -hz}, { hx, -hy, -hz},
            { hx,  hy, -hz}, {-hx,  hy, -hz},
            {-hx, -hy,  hz}, { hx, -hy,  hz},
            { hx,  hy,  hz}, {-hx,  hy,  hz}
        };
        double[][] world = new double[8][3];
        for (int i = 0; i < 8; i++) {
            world[i] = localToWorld(localVerts[i][0], localVerts[i][1], localVerts[i][2]);
        }
        return world;
    }

    /**
     * Returns edge index pairs for the 12 edges of the box.
     */
    public int[][] getEdges() {
        return new int[][]{
            {0,1},{1,2},{2,3},{3,0}, // bottom
            {4,5},{5,6},{6,7},{7,4}, // top
            {0,4},{1,5},{2,6},{3,7}  // vertical
        };
    }

    /**
     * Returns face index tuples (quads) for the 6 faces.
     */
    public int[][] getFaces() {
        // Vertex winding is CCW when viewed from OUTSIDE each face, so the
        // computed normal (edge1 x edge2) points outward for correct lighting.
        return new int[][]{
            {0,3,2,1}, // bottom (normal -Y)
            {4,5,6,7}, // top    (normal +Y)
            {0,1,5,4}, // front  (-Z... faces viewer)
            {2,3,7,6}, // back
            {1,2,6,5}, // right
            {0,3,7,4}  // left
        };
    }

    @Override
    public String toString() {
        return String.format("%s at (%.1f,%.1f,%.1f) size=(%.2f,%.2f,%.2f)",
                getTypeName(), x, y, z, 2 * hx, 2 * hy, 2 * hz);
    }
}
