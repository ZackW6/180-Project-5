package renderer3d;

import java.awt.*;

/**
 * A point-light source represented as a scene object. It carries the light's
 * world position (and an optional color) and draws a small wireframe marker
 * so the light is visible in the scene. The {@link RenderContext} reads its
 * position to shade every other object (light-to-dark gradient).
 */
public class LightSource extends SceneObject {
    private final double radius;
    private double range = 22.0;       // distance over which this light fades
    private double intensity = 1.15;   // brightness multiplier

    public LightSource(double x, double y, double z, int color) {
        this(x, y, z, 0.35, color);
    }

    public LightSource(double x, double y, double z, double radius, int color) {
        super(x, y, z, color);
        this.radius = radius;
    }

    public double getRadius() { return radius; }

    public double getRange() { return range; }
    public LightSource setRange(double range) { this.range = range; return this; }

    public double getIntensity() { return intensity; }
    public LightSource setIntensity(double intensity) { this.intensity = intensity; return this; }

    /** The light's position in its own local space (== object position). */
    public double[] getPosition() { return new double[]{ x, y, z }; }

    /** The light's TRUE world position, composing through any parent group. */
    public double[] getWorldPosition() { return worldCenter(); }

    @Override
    public boolean collidesWith(double px, double py, double pz) {
        return false; // light markers are not solid
    }

    @Override
    public double[] resolveCollision(double px, double py, double pz) {
        return new double[]{ px, py, pz };
    }

    @Override
    public double getBoundingRadius() { return radius; }

    @Override
    public double getVolume() { return 0; }

    @Override
    public double getSurfaceArea() { return 0; }

    @Override
    public String getTypeName() { return "Light"; }

    @Override
    public void render(Graphics2D g2, RenderContext ctx) {
        // A tiny unlit (bright) cube marker so the light's location is obvious.
        Color color = new Color(getColor());
        double r = radius;
        double[][] verts = {
            localToWorld(-r, -r, -r), localToWorld( r, -r, -r),
            localToWorld( r,  r, -r), localToWorld(-r,  r, -r),
            localToWorld(-r, -r,  r), localToWorld( r, -r,  r),
            localToWorld( r,  r,  r), localToWorld(-r,  r,  r)
        };
        int[][] edges = {
            {0,1},{1,2},{2,3},{3,0},
            {4,5},{5,6},{6,7},{7,4},
            {0,4},{1,5},{2,6},{3,7}
        };
        // Lights are drawn at full brightness (not shaded by themselves).
        g2.setColor(color.brighter());
        for (int[] e : edges) {
            ctx.drawWorldLine(g2,
                verts[e[0]][0], verts[e[0]][1], verts[e[0]][2],
                verts[e[1]][0], verts[e[1]][1], verts[e[1]][2],
                color.brighter());
        }
    }

    @Override
    public String toString() {
        return String.format("Light at (%.1f,%.1f,%.1f)", x, y, z);
    }
}
