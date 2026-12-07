package renderer3d;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Abstract base class for all 3D scene objects.
 * Stores position, rotation, and provides abstract methods for
 * collision detection and size measurement.
 *
 * Filled geometry is exposed as a list of baked, light-shaded
 * {@link RenderContext.Poly} faces via {@link #getPolys(RenderContext)}. The
 * bake is cached and only rebuilt when the object's transform or color changes
 * (or the light moves), so lighting math runs once, not every frame.
 */
public abstract class SceneObject {
    // Position in world space
    protected double x, y, z;
    // Rotation in radians (pitch, yaw, roll)
    protected double rotX, rotY, rotZ;
    // Color for rendering
    protected int color;

    // Optional parent in a composite (Group). When set, localToWorld composes
    // through the parent chain so this object lives in the group's local space.
    protected SceneObject parent;

    // Cached baked faces; rebuilt lazily when the world transform changes.
    private List<RenderContext.Poly> bakeCache;
    // Light version the cache was built for (re-bake if the light set changes).
    private int bakeLightVersion = -1;

    public SceneObject(double x, double y, double z, int color) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.rotX = 0;
        this.rotY = 0;
        this.rotZ = 0;
        this.color = color;
    }

    // --- Getters and Setters ---

    public double getX() { return x; }
    public double getY() { return y; }
    public double getZ() { return z; }

    public void setPosition(double x, double y, double z) {
        this.x = x; this.y = y; this.z = z;
        onTransformDirty();
    }

    public SceneObject getParent() { return parent; }
    public void setParent(SceneObject p) { this.parent = p; }

    public double getRotX() { return rotX; }
    public double getRotY() { return rotY; }
    public double getRotZ() { return rotZ; }

    public void setRotation(double rotX, double rotY, double rotZ) {
        this.rotX = rotX; this.rotY = rotY; this.rotZ = rotZ;
        onTransformDirty();
    }

    public int getColor() { return color; }
    public void setColor(int color) { this.color = color; onTransformDirty(); }

    /** Discard this object's cached bake so it is rebuilt on next getPolys(). */
    protected void invalidateBake() { bakeCache = null; }

    /**
     * Discard this object's bake AND, for composites, every descendant's. The
     * default only clears this object; {@link Group} overrides it to recurse
     * into its children (used when a group's transform moves descendants in
     * world space, which does NOT bump each child's own transform).
     */
    protected void invalidateBakeTree() { invalidateBake(); }

    /**
     * Mark this object (and any ancestor composite) as needing a re-bake. The
     * default implementation clears this cache and walks up the parent chain.
     * {@link Group} overrides it to also dirty its descendants.
     */
    protected void onTransformDirty() {
        bakeCache = null;
        if (parent != null) parent.onTransformDirty();
    }

    /**
     * Return this object's baked, shaded faces, rebuilding them if the
     * transform or the scene lights changed since the last bake.
     */
    public List<RenderContext.Poly> getPolys(RenderContext ctx) {
        if (bakeCache == null || ctx.getLightVersion() != bakeLightVersion) {
            List<RenderContext.Poly> out = new ArrayList<>();
            collectPolygons(ctx, out);
            bakeCache = out;
            bakeLightVersion = ctx.getLightVersion();
        }
        return bakeCache;
    }

    /**
     * Subclasses with filled geometry override this to add their baked faces to
     * {@code out}, using {@link RenderContext#bakeFace}. Default: no faces.
     */
    protected void collectPolygons(RenderContext ctx, List<RenderContext.Poly> out) {
    }

    /**
     * Check if a point (e.g., player position) collides with this object.
     * @return true if the point is inside or touching the object
     */
    public abstract boolean collidesWith(double px, double py, double pz);

    /**
     * Given a point (the player) that is currently overlapping this object,
     * return the nearest non-overlapping position as {x, y, z}. The default
     * implementation pushes the point radially out to the bounding radius in
     * the XZ plane; shapes with flat faces or non-uniform axes should override
     * this to avoid shoving the player too far (e.g. a cube's bounding radius
     * reaches its corner, not its face).
     */
    public double[] resolveCollision(double px, double py, double pz) {
        // Measure against the WORLD center so a shape nested inside a Group is
        // pushed out correctly (its local x/z are not world coordinates).
        double[] wc = worldCenter();
        double dx = px - wc[0], dz = pz - wc[2];
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 0.001) dist = 0.001;
        double radius = getBoundingRadius();
        if (dist >= radius) return new double[]{ px, py, pz };
        double push = radius - dist + 0.05;
        return new double[]{ px + (dx / dist) * push, py, pz + (dz / dist) * push };
    }

    /**
     * Recursively gather every {@link LightSource} in this object's subtree.
     * The default adds this object itself when it is a light; {@link Group}
     * overrides it to also visit its children. Used to register all lights
     * (including those nested inside composite prefabs) with the renderer.
     */
    public void collectLights(List<LightSource> out) {
        if (this instanceof LightSource) out.add((LightSource) this);
    }

    /**
     * Get the bounding radius of this object (used for frustum culling
     * and simple distance checks).
     */
    public abstract double getBoundingRadius();

    /**
     * Get the volume of this object.
     */
    public abstract double getVolume();

    /**
     * Get the surface area of this object.
     */
    public abstract double getSurfaceArea();

    /**
     * Return a human-readable name for this object type.
     */
    public abstract String getTypeName();

    /**
     * Render this object onto the canvas directly. Most solid shapes instead
     * contribute baked faces through {@link #collectPolygons} and are drawn by
     * the global {@link RenderContext#drawPolygons} pass, so their render() is
     * a no-op. Objects that draw custom lines (e.g. the light marker) override
     * this.
     */
    public void render(Graphics2D g2, RenderContext ctx) {
    }

    /**
     * Get the distance from this object's center to a point.
     */
    public double distanceTo(double px, double py, double pz) {
        double[] wc = worldCenter();
        double dx = wc[0] - px, dy = wc[1] - py, dz = wc[2] - pz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Rotate a local-space point by this object's rotation,
     * then translate to world position.
     */
    public double[] localToWorld(double lx, double ly, double lz) {
        double[] r = rotatePoint(lx, ly, lz);
        double wx = r[0] + x, wy = r[1] + y, wz = r[2] + z;
        // Compose through the parent chain so objects can live inside a Group.
        if (parent != null) return parent.localToWorld(wx, wy, wz);
        return new double[]{ wx, wy, wz };
    }

    /** This object's own origin expressed in world space (for bake normals). */
    protected double[] worldCenter() {
        return localToWorld(0, 0, 0);
    }

    /**
     * Transform a world-space offset into this object's local space by
     * applying the inverse rotation. Used for collision tests against
     * oriented shapes.
     */
    protected double[] inverseRotatePoint(double px, double py, double pz) {
        // Inverse Z
        double cosZ = Math.cos(-rotZ), sinZ = Math.sin(-rotZ);
        double x1 = px * cosZ - py * sinZ;
        double y1 = px * sinZ + py * cosZ;
        // Inverse Y
        double cosY = Math.cos(-rotY), sinY = Math.sin(-rotY);
        double x2 = x1 * cosY + pz * sinY;
        double z2 = -x1 * sinY + pz * cosY;
        // Inverse X
        double cosX = Math.cos(-rotX), sinX = Math.sin(-rotX);
        double y3 = y1 * cosX - z2 * sinX;
        double z3 = y1 * sinX + z2 * cosX;
        return new double[]{ x2, y3, z3 };
    }

    /**
     * Apply rotation (X, Y, Z order) to a point.
     */
    protected double[] rotatePoint(double px, double py, double pz) {
        // Rotate around X
        double cosX = Math.cos(rotX), sinX = Math.sin(rotX);
        double y1 = py * cosX - pz * sinX;
        double z1 = py * sinX + pz * cosX;
        // Rotate around Y
        double cosY = Math.cos(rotY), sinY = Math.sin(rotY);
        double x2 = px * cosY + z1 * sinY;
        double z2 = -px * sinY + z1 * cosY;
        // Rotate around Z
        double cosZ = Math.cos(rotZ), sinZ = Math.sin(rotZ);
        double x3 = x2 * cosZ - y1 * sinZ;
        double y3 = x2 * sinZ + y1 * cosZ;
        return new double[]{ x3, y3, z2 };
    }

    @Override
    public String toString() {
        return String.format("%s at (%.1f, %.1f, %.1f)", getTypeName(), x, y, z);
    }
}
