package renderer3d;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Entry point: builds a small test world with a few shapes, places a player,
 * and launches the JFrame renderer.
 *
 * World convention: Y is up. The player moves on the XZ plane. Shapes rest
 * on the ground (their lowest point at y = 0).
 */
public class TestWorld {
    public static void main(String[] args) {
        List<SceneObject> world = new ArrayList<>();

        // Floor: a large subdivided plane at y = 0. The subdivision lets the
        // point light produce a smooth light-to-dark gradient across it.
        Plane floor = new Plane(0, 0, 0, 60, 60, 24, new Color(70, 130, 70).getRGB());

        // A single point light high above the scene center drives all shading.
        LightSource light = new LightSource(0, 14, 4, Color.YELLOW.getRGB());

        // Cube of side 2 resting on the ground -> center y = 1
        Cube cube = new Cube(3, 1, 5, 1.0, Color.ORANGE.getRGB());
        cube.setRotation(0, Math.toRadians(30), 0);

        // Sphere of radius 1.2 -> center y = 1.2
        Sphere sphere = new Sphere(-4, 1.2, 6, 1.2, Color.CYAN.getRGB());

        // Pyramid with base side 2, height 2.5 -> base at y=0 so center y = height/2
        double pyrH = 2.5;
        Pyramid pyramid = new Pyramid(0, pyrH / 2.0, -6, 1.0, pyrH, new Color(180, 90, 220).getRGB());
        pyramid.setRotation(0, Math.toRadians(45), 0);

        // A couple more shapes for a richer scene
        Cube tallCube = new Cube(8, 2.0, -3, 2.0, new Color(230, 80, 80).getRGB());
        Sphere smallSphere = new Sphere(6, 0.6, -8, 0.6, new Color(120, 220, 120).getRGB());

        // General rectangular prism: half-extents (hx, hy, hz). Resting on the
        // ground means its center y equals its half-height (hy).
        Box slab = new Box(-7, 0.5, -3, 1.5, 0.5, 1.0, new Color(90, 160, 230).getRGB());
        slab.setRotation(0, Math.toRadians(20), 0);

        // General ellipsoid: semi-axes (rx, ry, rz). Center y equals its ry so
        // its lowest point rests at y = 0.
        Ellipsoid egg = new Ellipsoid(2, 1.4, -9, 0.9, 1.4, 1.2, new Color(230, 160, 70).getRGB());

        // A few extra objects to fill out the shaded scene.
        Box tower = new Box(-10, 1.5, 6, 0.8, 1.5, 0.8, new Color(200, 120, 200).getRGB());
        Ellipsoid blob = new Ellipsoid(9, 0.9, 8, 1.3, 0.9, 1.1, new Color(80, 200, 200).getRGB());
        Cube smallCube = new Cube(-2, 0.6, 9, 0.6, new Color(230, 200, 90).getRGB());
        smallCube.setRotation(0, Math.toRadians(15), 0);

        world.add(floor);
        world.add(light);
        world.add(cube);
        world.add(sphere);
        world.add(pyramid);
        world.add(tallCube);
        world.add(smallSphere);
        world.add(slab);
        world.add(egg);
        world.add(tower);
        world.add(blob);
        world.add(smallCube);

        // Print size measurements to the console as a sanity check
        System.out.println("=== Test World Objects ===");
        for (SceneObject obj : world) {
            System.out.printf("%s%n", obj);
            System.out.printf("  volume=%.2f surfaceArea=%.2f boundingRadius=%.2f%n",
                    obj.getVolume(), obj.getSurfaceArea(), obj.getBoundingRadius());
        }

        // Player starts a few units back looking toward the origin, eye height ~1.5
        Player player = new Player(0, 1.5, 14);

        // Launch the renderer on the Swing EDT
        SwingUtilities.invokeLater(() -> new Renderer(player, world));
    }
}
