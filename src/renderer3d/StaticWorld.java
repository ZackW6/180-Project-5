package renderer3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * A small handcrafted scene used for visual/regression testing of the renderer,
 * lighting and the {@link Character} collision body. Unlike {@link GameWorld} it
 * is a fixed set of objects built once: a walled arena with a few obstacles
 * (boxes, a sphere, a pyramid, columns), some houses, light poles and sidewalks.
 *
 * Because the geometry and lights are static, every face bakes exactly once and
 * never re-bakes — ideal for eyeballing shading, occlusion and phasing fixes.
 */
public class StaticWorld implements World {
    private final List<SceneObject> objects = new ArrayList<>();
    private final List<SceneObject> colliders = new ArrayList<>();
    private final List<LightSource> lights = new ArrayList<>();

    private final double wallH = 4.0;
    private boolean registered = false;

    public StaticWorld() {
        build();
    }

    private void build() {
        int floorColor = new Color(70, 78, 70).getRGB();
        int ceilColor  = new Color(46, 48, 58).getRGB();
        int stone      = new Color(120, 118, 128).getRGB();

        // Ground + roof of the arena.
        addSolid(new Box(0, -0.5, 0, 40, 0.5, 40, floorColor));
        addSolid(new Box(0, wallH + 0.5, 0, 40, 0.5, 40, ceilColor));

        // Perimeter walls (four thin boxes forming a room ~ 60 x 60).
        double b = 30;
        addSolid(new Box(0, wallH / 2, -b, b, wallH / 2, 0.5, stone)); // back
        addSolid(new Box(0, wallH / 2,  b, b, wallH / 2, 0.5, stone)); // front
        addSolid(new Box(-b, wallH / 2, 0, 0.5, wallH / 2, b, stone)); // left
        addSolid(new Box( b, wallH / 2, 0, 0.5, wallH / 2, b, stone)); // right

        // Assorted obstacles (test shapes + the collider body).
        addSolid(new Box(-8, 1.5, 6, 2.0, 1.5, 2.0, new Color(150, 80, 70).getRGB()));
        addSolid(new Cube(8, 1.5, -6, 2.0, new Color(70, 120, 160).getRGB()));
        addSolid(new Sphere(-6, 2.0, -8, 2.0, new Color(90, 160, 90).getRGB()));
        addSolid(new Pyramid(10, 0, 8, 3.0, 4.0, new Color(180, 160, 90).getRGB()));

        // A couple of columns to test thin-cylinder collision.
        addSolid(new Box(0, wallH / 2, 0, 0.6, wallH / 2, 0.6, stone));
        addSolid(new Box(14, wallH / 2, 14, 0.6, wallH / 2, 0.6, stone));
        addSolid(new Box(-14, wallH / 2, -14, 0.6, wallH / 2, 0.6, stone));

        // Prefab neighborhood corner: houses + sidewalks.
        Group houses = new Group(-18, 0, 16);
        houses.add(Prefabs.house(0, 0, 4.0, 3.4, 2.8, 1.6,
                new Color(200, 160, 120).getRGB(), new Color(120, 60, 50).getRGB()));
        houses.add(Prefabs.house(7, 0, 4.0, 3.4, 2.8, 1.6,
                new Color(170, 150, 190).getRGB(), new Color(80, 70, 110).getRGB()));
        houses.add(Prefabs.sidewalk(3.5, 4.2, 12));
        add(houses);

        // Light poles: each carries a real LightSource bulb.
        Group poleA = Prefabs.lightPole(20, -20, 6.0, 1.2,
                new Color(255, 230, 170).getRGB(), 18.0, 1.3);
        Group poleB = Prefabs.lightPole(-20, -20, 6.0, 1.2,
                new Color(170, 210, 255).getRGB(), 18.0, 1.3);
        add(poleA);
        add(poleB);

        // Collect every LightSource in the scene (recursively) for registration.
        List<LightSource> found = new ArrayList<>();
        for (SceneObject o : objects) o.collectLights(found);
        lights.addAll(found);
    }

    /** Add an object for rendering. */
    private void add(SceneObject o) { objects.add(o); }

    /** Add an object that is both drawn and solid to the player. */
    private void addSolid(SceneObject o) { objects.add(o); colliders.add(o); }

    @Override
    public void update(double px, double pz) {
        // Static scene: nothing streams in or out.
    }

    @Override
    public List<SceneObject> getRenderObjects() { return objects; }

    @Override
    public List<SceneObject> getColliders() { return colliders; }

    @Override
    public void syncLights(RenderContext ctx) {
        // Register the fixed set of light poles/houses once; the light list never
        // changes, so after the first call this is a no-op (no re-bakes).
        if (registered) return;
        registered = true;
        ctx.clearLights();
        ctx.setAmbient(0.28);
        for (LightSource L : lights) {
            double[] p = L.getWorldPosition();
            ctx.addLight(p[0], p[1], p[2], L.getRange(), L.getIntensity(), L.getColor());
        }
    }

    @Override
    public String describe() {
        return String.format("StaticWorld  objects=%d  lights=%d", objects.size(), lights.size());
    }
}
