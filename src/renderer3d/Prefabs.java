package renderer3d;

import java.awt.Color;

/**
 * Factory methods for reusable composite {@link Group} prefabs: a light pole,
 * a house, and a sidewalk. Each builder assembles simple shapes in the group's
 * OWN local space (origin at the object's base, resting on y = 0, "front" facing
 * +Z) and returns the Group. Callers then place/rotate the whole assembly with
 * {@link Group#setPosition} and {@link Group#setRotation} — every part follows
 * because children compose their transforms through the parent chain.
 *
 * This is the payoff of the Group abstraction: build once, drop many copies into
 * the world, and (for light poles) each copy carries its own real point light.
 */
public final class Prefabs {
    private Prefabs() {}

    /**
     * A street light pole: a plinth, a tall pole, a horizontal arm, and a glowing
     * bulb that is itself a {@link LightSource} (so it lights the surroundings).
     *
     * @param bx, bz     base position on the ground (world)
     * @param height     pole height
     * @param reach      how far the arm extends in +X
     * @param bulbColor  light color
     * @param range      light falloff distance
     * @param intensity  light brightness
     */
    public static Group lightPole(double bx, double bz, double height,
                                  double reach, int bulbColor,
                                  double range, double intensity) {
        Group g = new Group(bx, 0, bz);

        int metal = new Color(60, 62, 70).getRGB();
        int dark  = new Color(40, 42, 48).getRGB();

        // Plinth + pole.
        g.add(new Box(0, 0.12, 0, 0.32, 0.12, 0.32, dark));
        g.add(new Box(0, height / 2.0, 0, 0.12, height / 2.0, 0.12, metal));
        // Horizontal arm toward +X near the top.
        g.add(new Box(reach / 2.0, height - 0.15, 0, reach / 2.0, 0.10, 0.10, metal));
        // A little lamp housing at the arm's end.
        g.add(new Box(reach, height - 0.32, 0, 0.24, 0.12, 0.24, dark));

        // The bulb: a real light source placed just under the housing.
        LightSource bulb = new LightSource(reach, height - 0.5, 0, 0.22, bulbColor)
                .setRange(range).setIntensity(intensity);
        g.add(bulb);

        return g;
    }

    /** Convenience: a default-height warm street light. */
    public static Group lightPole(double bx, double bz) {
        return lightPole(bx, bz, 6.0, 1.1,
                new Color(255, 230, 170).getRGB(), 16.0, 1.25);
    }

    /**
     * A house: box walls, a square pyramid roof, a door and two windows on the
     * front (+Z) face, plus a warm porch light. Sits on y = 0 facing +Z; rotate
     * the returned Group to face a different way.
     *
     * @param bx, bz  center of the footprint on the ground (world)
     * @param w, d    full width (X) and depth (Z) of the walls
     * @param wallH   wall height
     * @param roofH   roof peak height above the walls
     */
    public static Group house(double bx, double bz, double w, double d,
                              double wallH, double roofH,
                              int wallColor, int roofColor) {
        Group g = new Group(bx, 0, bz);

        int trim   = new Color(245, 240, 225).getRGB();
        int door   = new Color(96, 60, 36).getRGB();
        int glass  = new Color(150, 210, 240).getRGB();

        // Walls.
        g.add(new Box(0, wallH / 2.0, 0, w / 2.0, wallH / 2.0, d / 2.0, wallColor));

        // Roof: a square pyramid sized to overhang the larger footprint axis.
        double roofHalf = Math.max(w, d) / 2.0 + 0.35;
        g.add(new Pyramid(0, wallH + roofH / 2.0, 0, roofHalf, roofH, roofColor));

        // Door (thin box protruding from the front face at z = +d/2).
        double doorH = Math.min(1.9, wallH * 0.75);
        double frontZ = d / 2.0 + 0.03;
        g.add(new Box(0, doorH / 2.0, frontZ, 0.45, doorH / 2.0, 0.05, door));

        // Two windows flanking the door.
        double winY = wallH * 0.6;
        double winX = w * 0.30;
        g.add(new Box(-winX, winY, frontZ, 0.42, 0.42, 0.04, glass));
        g.add(new Box( winX, winY, frontZ, 0.42, 0.42, 0.04, glass));
        // Window trim (slightly larger, behind the glass) for a framed look.
        g.add(new Box(-winX, winY, frontZ - 0.02, 0.5, 0.5, 0.03, trim));
        g.add(new Box( winX, winY, frontZ - 0.02, 0.5, 0.5, 0.03, trim));

        // Warm porch light above the door.
        LightSource porch = new LightSource(0, doorH + 0.35, frontZ + 0.25,
                0.18, new Color(255, 210, 150).getRGB())
                .setRange(9.0).setIntensity(1.0);
        g.add(porch);

        return g;
    }

    /** Convenience: a mid-sized blue-roofed house. */
    public static Group house(double bx, double bz) {
        return house(bx, bz, 4.0, 3.4, 2.6, 1.7,
                new Color(200, 160, 120).getRGB(),
                new Color(120, 60, 50).getRGB());
    }

    /**
     * A sidewalk slab: a slightly-raised, subdivided plane (so it takes a smooth
     * light gradient) with a low curb along its -Z edge. Raised a few centimeters
     * above y = 0 to avoid coplanar z-fighting with the grass floor beneath it.
     *
     * @param cx, cz  center position (world)
     * @param len     extent along X
     * @param wid     extent along Z
     * @param color   concrete color
     */
    public static Group sidewalk(double cx, double cz, double len, double wid, int color) {
        Group g = new Group(cx, 0.04, cz);

        // The walking surface (a flat plane in this group's local space).
        int divs = Math.max(4, (int) (len / 1.4));
        g.add(new Plane(0, 0, 0, len, wid, divs, color));

        // A small curb raised along the far (-Z) edge.
        int curbColor = new Color(150, 150, 150).getRGB();
        g.add(new Box(0, 0.08, -wid / 2.0, len / 2.0, 0.10, 0.12, curbColor));

        return g;
    }

    /** Convenience: a straight concrete sidewalk strip. */
    public static Group sidewalk(double cx, double cz, double len) {
        return sidewalk(cx, cz, len, 2.2, new Color(165, 165, 168).getRGB());
    }
}
