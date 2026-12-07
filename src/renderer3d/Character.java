package renderer3d;

import java.util.List;

/**
 * Base class for anything that moves through the world as a solid body: the
 * player now, enemies later. A Character owns a world position (its "anchor",
 * conventionally the eye/head point) and a human-sized ELLIPSOID collider
 * centered on that anchor.
 *
 * The point of the ellipsoid is that collision is no longer tested at a single
 * eye point (which let the head visually phase into walls). Instead we sample a
 * ring of points around the collider at the head height, so the body — and thus
 * the eyes — are kept a realistic distance clear of geometry.
 *
 * Crucially, this class does all the inflating itself. {@link SceneObject}s keep
 * their simple point-based {@code collidesWith}/{@code resolveCollision}
 * contracts unchanged, so adding more movers (enemies) needs no shape changes:
 * just extend Character.
 */
public class Character {
    // Anchor position in world space (the head/eye point for the player).
    protected double x, y, z;

    // Human-sized ellipsoid collider (half-axes). Centered on the anchor, so the
    // horizontal radius directly controls how far the eyes are held from walls.
    protected double colliderRx = 0.45;
    protected double colliderRy = 0.90;   // vertical half-height of the body
    protected double colliderRz = 0.45;

    // Number of sample points sampled around the collider's horizontal ring.
    private static final int RING_SAMPLES = 12;
    // How many ejection passes to run over the scene (resolves overlapping shapes).
    private static final int SOLVE_PASSES = 3;

    public Character(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    // --- Collider configuration -------------------------------------------

    public double getColliderRx() { return colliderRx; }
    public double getColliderRy() { return colliderRy; }
    public double getColliderRz() { return colliderRz; }

    /**
     * Set the ellipsoid half-axes. A human default is roughly 0.45 / 0.9 / 0.45
     * (about 0.9 m wide, 1.8 m tall). Larger horizontal radii push the eyes
     * further from surfaces.
     */
    public void setColliderSize(double rx, double ry, double rz) {
        this.colliderRx = rx;
        this.colliderRy = ry;
        this.colliderRz = rz;
    }

    // --- Position ---------------------------------------------------------

    public double getX() { return x; }
    public double getY() { return y; }
    public double getZ() { return z; }

    public void setPosition(double x, double y, double z) {
        this.x = x; this.y = y; this.z = z;
    }

    // --- Collision --------------------------------------------------------

    /**
     * The points sampled to represent this character's body for collision. The
     * anchor (head center) plus a ring around it at the same height. Testing
     * this ring is what keeps the head/eyes from phasing into geometry: the
     * effective collision margin around the anchor is the collider's horizontal
     * radius.
     */
    protected double[][] colliderSamples() {
        double[][] pts = new double[RING_SAMPLES + 1][3];
        pts[0] = new double[]{ x, y, z }; // anchor / head center
        for (int i = 0; i < RING_SAMPLES; i++) {
            double a = 2 * Math.PI * i / RING_SAMPLES;
            pts[i + 1][0] = x + colliderRx * Math.cos(a);
            pts[i + 1][1] = y;
            pts[i + 1][2] = z + colliderRz * Math.sin(a);
        }
        return pts;
    }

    /** True if any part of this character's collider overlaps {@code obj}. */
    public boolean collidesWith(SceneObject obj) {
        for (double[] p : colliderSamples()) {
            if (obj.collidesWith(p[0], p[1], p[2])) return true;
        }
        return false;
    }

    /**
     * Push this character out of every object it currently overlaps. Each shape
     * still only knows how to eject a single point, so we find a penetrating
     * sample, ask the shape where it would move that sample, and apply the same
     * translation to the whole body. Repeated over a few passes so the body
     * settles clear even when wedged between shapes.
     */
    public void resolveCollisions(List<SceneObject> objects) {
        for (int pass = 0; pass < SOLVE_PASSES; pass++) {
            boolean moved = false;
            for (SceneObject obj : objects) {
                if (!obj.collidesWith(x, y, z)) {
                    // Fast path: the anchor is clear; still check the ring.
                    if (!overlapsRing(obj)) continue;
                }
                double[] corrected = ejectFrom(obj);
                if (corrected[0] != x || corrected[1] != y || corrected[2] != z) {
                    x = corrected[0]; y = corrected[1]; z = corrected[2];
                    moved = true;
                }
            }
            if (!moved) break;   // fully resolved
        }
    }

    /** True if any ring (non-anchor) sample is inside {@code obj}. */
    private boolean overlapsRing(SceneObject obj) {
        double[][] pts = colliderSamples();
        for (int i = 1; i < pts.length; i++) {
            if (obj.collidesWith(pts[i][0], pts[i][1], pts[i][2])) return true;
        }
        return false;
    }

    /**
     * Return the character position (anchor) after ejecting it from {@code obj}.
     *
     * Several collider samples can penetrate the same shape at once (e.g. when
     * walking straight into a wall). Each shape's {@code resolveCollision}
     * already returns a full surface ejection plus a small margin, so summing
     * those per-sample corrections would over-shoot and fling the body far out —
     * the cause of the visible bounce/teleport. Instead we treat the push as a
     * single minimum-translation vector: we pick the penetrating sample whose
     * ejection is the largest (deepest), and translate the whole body by ONLY
     * that one vector. The body's ejection distance is then just enough to clear
     * the surface once, which settles the player smoothly against geometry
     * without overshoot.
     *
     * The anchor's Y (eye height) is preserved by the shapes' own resolve logic.
     */
    private double[] ejectFrom(SceneObject obj) {
        double bestX = 0, bestZ = 0;
        double bestLen = -1;
        for (double[] p : colliderSamples()) {
            if (!obj.collidesWith(p[0], p[1], p[2])) continue;
            // Where the shape would put this penetrating sample.
            double[] moved = obj.resolveCollision(p[0], p[1], p[2]);
            double ddx = moved[0] - p[0];
            double ddz = moved[2] - p[2];
            double len = ddx * ddx + ddz * ddz;
            // Keep the single deepest ejection; do NOT accumulate.
            if (len > bestLen) {
                bestLen = len;
                bestX = ddx;
                bestZ = ddz;
            }
        }
        return new double[]{ x + bestX, y, z + bestZ };
    }
}
