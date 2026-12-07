package renderer3d;

/**
 * A cube: a {@link Box} whose three half-extents are equal.
 * {@code size} is the half-length of a side, so the full edge length is 2*size.
 */
public class Cube extends Box {

    public Cube(double x, double y, double z, double size, int color) {
        super(x, y, z, size, size, size, color);
    }

    /** Full side length. */
    public double getSize() { return hx * 2; }

    /** Half side length. */
    public double getHalfSize() { return hx; }

    @Override
    public String getTypeName() {
        return "Cube";
    }

    @Override
    public String toString() {
        return String.format("Cube at (%.1f,%.1f,%.1f) size=%.2f", x, y, z, hx * 2);
    }
}
