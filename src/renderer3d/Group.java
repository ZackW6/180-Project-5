package renderer3d;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * A composite {@link SceneObject} that owns many child objects in its own local
 * space. Because each child composes its transform through its {@code parent}
 * chain (see {@link SceneObject#localToWorld}), a Group gives children an
 * independent, reusable local coordinate system: build a light pole, house, or
 * sidewalk once around the group's local origin, then simply place/rotate the
 * Group in the world and every part follows.
 *
 * A Group also transparently forwards the things the renderer cares about:
 *  - baked faces ({@link #collectPolygons}) are the union of its children's;
 *  - lights ({@link #collectLights}) are gathered recursively from children;
 *  - custom overlays (e.g. a nested {@link LightSource} marker) are drawn by
 *    {@link #render}; and
 *  - collisions ({@link #collidesWith}/{@link #resolveCollision}) delegate to
 *    whichever child the player is touching.
 *
 * Transform caching is kept correct in both directions: moving the Group shifts
 * every child in world space, so {@link #invalidateBakeTree()} dirties the whole
 * subtree, while a child's own transform change dirties the child and walks up
 * through {@link #onTransformDirty()}.
 */
public class Group extends SceneObject {
    private final List<SceneObject> children = new ArrayList<>();

    public Group(double x, double y, double z) {
        super(x, y, z, 0xFFBBBBBB);
    }

    public Group() {
        this(0, 0, 0);
    }

    /** Add a child (living in this group's local space). Returns this for chaining. */
    public Group add(SceneObject o) {
        if (o == null || o == this) return this;
        o.setParent(this);
        children.add(o);
        invalidateBakeTree();
        return this;
    }

    public List<SceneObject> getChildren() { return children; }

    // --- Cache invalidation -----------------------------------------------

    /**
     * A change to the Group's own transform moves its children in world space
     * (even though each child's local transform is unchanged), so invalidate the
     * entire subtree's baked faces, then propagate up to any ancestor group.
     */
    @Override
    protected void onTransformDirty() {
        invalidateBakeTree();
        if (parent != null) parent.onTransformDirty();
    }

    /** Clear this group's bake plus every descendant's (recursively). */
    @Override
    protected void invalidateBakeTree() {
        invalidateBake();
        for (int i = 0; i < children.size(); i++) children.get(i).invalidateBakeTree();
    }

    // --- Geometry / lighting aggregation ----------------------------------

    @Override
    protected void collectPolygons(RenderContext ctx, List<RenderContext.Poly> out) {
        // Aggregate the children's already-world-space baked faces. LightSource
        // has no baked faces (its getPolys is empty); its marker is drawn by render().
        for (int i = 0; i < children.size(); i++) {
            out.addAll(children.get(i).getPolys(ctx));
        }
    }

    @Override
    public void render(Graphics2D g2, RenderContext ctx) {
        // Let children that draw custom overlays (light markers) render.
        for (int i = 0; i < children.size(); i++) children.get(i).render(g2, ctx);
    }

    @Override
    public void collectLights(List<LightSource> out) {
        for (int i = 0; i < children.size(); i++) children.get(i).collectLights(out);
    }

    // --- Collision ---------------------------------------------------------

    @Override
    public boolean collidesWith(double px, double py, double pz) {
        for (int i = 0; i < children.size(); i++) {
            if (children.get(i).collidesWith(px, py, pz)) return true;
        }
        return false;
    }

    @Override
    public double[] resolveCollision(double px, double py, double pz) {
        double[] p = { px, py, pz };
        for (int i = 0; i < children.size(); i++) {
            SceneObject c = children.get(i);
            if (c.collidesWith(p[0], p[1], p[2])) {
                p = c.resolveCollision(p[0], p[1], p[2]);
            }
        }
        return p;
    }

    // --- Size measurements -------------------------------------------------

    @Override
    public double getBoundingRadius() {
        double[] wc = worldCenter();
        double max = 0;
        for (int i = 0; i < children.size(); i++) {
            SceneObject c = children.get(i);
            double d = c.distanceTo(wc[0], wc[1], wc[2]) + c.getBoundingRadius();
            if (d > max) max = d;
        }
        return max;
    }

    @Override
    public double getVolume() {
        double v = 0;
        for (int i = 0; i < children.size(); i++) v += children.get(i).getVolume();
        return v;
    }

    @Override
    public double getSurfaceArea() {
        double a = 0;
        for (int i = 0; i < children.size(); i++) a += children.get(i).getSurfaceArea();
        return a;
    }

    @Override
    public String getTypeName() {
        return "Group";
    }

    @Override
    public String toString() {
        return String.format("Group at (%.1f,%.1f,%.1f) with %d children",
                x, y, z, children.size());
    }
}
