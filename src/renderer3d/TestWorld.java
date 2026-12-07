package renderer3d;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Entry point: builds a small night-time neighborhood out of reusable composite
 * {@link Group} prefabs (houses, light poles, sidewalks) placed around a grass
 * floor, plus a few showcase shapes near the origin. Launches the JFrame
 * renderer.
 *
 * World convention: Y is up. The player moves on the XZ plane. Prefabs rest on
 * the ground (their lowest point at y = 0) and are placed/rotated purely through
 * their Group transform, thanks to the parent-composed localToWorld chain.
 */
public class TestWorld {
    public static void main(String[] args) {
        List<SceneObject> world = new ArrayList<>();

        // Grass floor: one large subdivided plane at y = 0. Its cells let the many
        // point lights paint smooth light-to-dark gradients across the ground.
        Plane floor = new Plane(0, 0, 0, 70, 70, 34, new Color(48, 92, 52).getRGB());
        world.add(floor);

        // --- Sidewalks: a cross of concrete paths through the center ----------
        int concrete = new Color(168, 168, 172).getRGB();
        world.add(Prefabs.sidewalk(0, 0, 46, 3.0, concrete));        // along X
        world.add(rotate(Prefabs.sidewalk(0, 0, 46, 3.0, concrete), Math.PI / 2)); // along Z
        world.add(Prefabs.sidewalk(0, -13, 46, 3.0, concrete));      // parallel street
        world.add(Prefabs.sidewalk(0, 13, 46, 3.0, concrete));       // parallel street

        // --- Houses: two rows facing the central walk -------------------------
        int wallA = new Color(205, 168, 128).getRGB();
        int wallB = new Color(150, 170, 190).getRGB();
        int roofRed = new Color(120, 58, 50).getRGB();
        int roofBlue = new Color(58, 74, 110).getRGB();

        // North row (behind the z = -13 sidewalk), facing +Z toward the walk.
        world.add(Prefabs.house(-14, -17.5, 5.0, 4.0, 2.8, 1.8, wallA, roofRed));
        world.add(Prefabs.house( -4, -17.5, 5.0, 4.0, 2.8, 1.8, wallB, roofBlue));
        world.add(Prefabs.house(  6, -17.5, 5.0, 4.0, 2.8, 1.8, wallA, roofBlue));
        world.add(Prefabs.house( 16, -17.5, 5.0, 4.0, 2.8, 1.8, wallB, roofRed));

        // South row (behind the z = +13 sidewalk), facing -Z (rotated 180deg).
        world.add(rotate(Prefabs.house(-14, 17.5, 5.0, 4.0, 2.8, 1.8, wallB, roofBlue), Math.PI));
        world.add(rotate(Prefabs.house( -4, 17.5, 5.0, 4.0, 2.8, 1.8, wallA, roofRed), Math.PI));
        world.add(rotate(Prefabs.house(  6, 17.5, 5.0, 4.0, 2.8, 1.8, wallB, roofRed), Math.PI));
        world.add(rotate(Prefabs.house( 16, 17.5, 5.0, 4.0, 2.8, 1.8, wallA, roofBlue), Math.PI));

        // --- Light poles lining the central sidewalk --------------------------
        // Warm sodium street lights; each pole carries its own real LightSource,
        // so together they flood the paths with overlapping pools of light.
        int warm = new Color(255, 224, 170).getRGB();
        int cool = new Color(190, 210, 255).getRGB();
        double[] xs = { -20, -12, -4, 4, 12, 20 };
        for (int i = 0; i < xs.length; i++) {
            int col = (i % 2 == 0) ? warm : cool;
            Group pole = Prefabs.lightPole(xs[i], -2.6, 6.0, 1.1, col, 17.0, 1.35);
            world.add(pole);
            // Mirror across the walk so the path is lit from both sides.
            world.add(Prefabs.lightPole(xs[i], 2.6, 6.0, -1.1, col, 17.0, 1.35));
        }

        // A couple of poles on the cross street too.
        world.add(rotate(Prefabs.lightPole(-2.6, 8, 6.0, 1.1, warm, 16.0, 1.3), -Math.PI / 2));
        world.add(rotate(Prefabs.lightPole(-2.6, -8, 6.0, 1.1, cool, 16.0, 1.3), Math.PI / 2));

        // --- A lone overhead light high above the plaza -----------------------
        world.add(new LightSource(0, 16, 0, 0.4, new Color(255, 250, 230).getRGB())
                .setRange(48.0).setIntensity(0.9));

        // --- A few showcase shapes near the origin ----------------------------
        Cube cube = new Cube(3, 1, 5, 1.0, Color.ORANGE.getRGB());
        cube.setRotation(0, Math.toRadians(30), 0);
        world.add(cube);

        Sphere sphere = new Sphere(-4, 1.2, 6, 1.2, Color.CYAN.getRGB());
        world.add(sphere);

        double pyrH = 2.5;
        Pyramid pyramid = new Pyramid(0, pyrH / 2.0, -6, 1.0, pyrH,
                new Color(180, 90, 220).getRGB());
        pyramid.setRotation(0, Math.toRadians(45), 0);
        world.add(pyramid);

        // Player starts a few units back looking toward the neighborhood, eye ~1.6.
        Player player = new Player(0, 1.6, 6);

        // Launch the renderer on the Swing EDT
        SwingUtilities.invokeLater(() -> new Renderer(player, world));
    }

    /** Rotate a group about its own local origin (yaw around Y) and return it. */
    private static Group rotate(Group g, double yaw) {
        g.setRotation(0, yaw, 0);
        return g;
    }
}
