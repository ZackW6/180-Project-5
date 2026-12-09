package renderer3d;

import javax.swing.SwingUtilities;
import java.util.Random;

/**
 * Entry point for the 3D maze game.
 *
 * Two worlds are available, both driven through the {@link World} interface:
 *  - GameWorld (default): an infinite, seeded, streaming procedural maze with
 *    walls and ceilings carved into mostly-pathways with dead-ends, plus
 *    occasional open areas (plazas, pillar halls, neighborhoods) and long
 *    straight sewer runs, and sparse streaming lamps. The same seed always
 *    regenerates the identical world, and only chunks near the player exist in
 *    memory at any time (see {@link GameWorld}).
 *  - StaticWorld ({@code -static}): a small handcrafted arena of shapes, houses,
 *    light poles and sidewalks, used to visually test the renderer, lighting and
 *    collision.
 *
 * Usage:
 *   java renderer3d.TestWorld                 // procedural, random seed
 *   java renderer3d.TestWorld 12345           // procedural, seed 12345
 *   java renderer3d.TestWorld -static         // handcrafted test world
 *
 * World convention: Y is up, the player walks on the XZ plane at eye height ~1.6,
 * resting on the floor at y = 0.
 */
public class TestWorld {
    private static final double EYE_HEIGHT = 1.6;

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("-static")) {
            launchStatic();
            return;
        }

        // Roll a fresh seed each game unless one is provided on the command line.
        long seed = (args.length > 0)
                ? Long.parseLong(args[0])
                : new Random().nextLong();

        // Level 1 is the overgrown town; it carries a chance of an exit portal that
        // the Renderer follows up into Level 2 (service tunnels). See Level.neighborhood().
        GameWorld world = new GameWorld(seed, Level.neighborhood());

        // Spawn on a guaranteed-open cell near the origin.
        double[] spawn = world.getGenerator().findSpawn();
        Player player = new Player(spawn[0], EYE_HEIGHT, spawn[1]);

        // Prime the streaming window before the first frame so the view is full.
        world.update(player.getX(), player.getZ());

        System.out.printf("Procedural maze seed = %d (spawn %.1f, %.1f)%n",
                seed, spawn[0], spawn[1]);

        // Launch the renderer on the Swing EDT.
        SwingUtilities.invokeLater(() -> new Renderer(player, world));
    }

    /** Launch the handcrafted test scene near its center. */
    private static void launchStatic() {
        StaticWorld world = new StaticWorld();
        Player player = new Player(0, EYE_HEIGHT, 22);
        System.out.println("StaticWorld test scene");
        SwingUtilities.invokeLater(() -> new Renderer(player, world));
    }
}
