package renderer3d;

/**
 * A sphere: an {@link Ellipsoid} whose three semi-axes are equal.
 */
public class Sphere extends Ellipsoid {

    public Sphere(double x, double y, double z, double radius, int color) {
        super(x, y, z, radius, radius, radius, color);
    }

    public double getRadius() { return rx; }

    @Override
    public String getTypeName() {
        return "Sphere";
    }

    @Override
    public String toString() {
        return String.format("Sphere at (%.1f,%.1f,%.1f) r=%.2f", x, y, z, rx);
    }
}
