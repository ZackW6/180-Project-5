package renderer3d;

import java.util.List;

/**
 * A world is anything the {@link Renderer} can drive: it streams/holds scene
 * geometry, exposes the objects to draw and to collide with, advances its own
 * state each frame, and configures its own lighting.
 *
 * Two implementations exist:
 *  - {@link StaticWorld}: a small handcrafted scene used for visual/regression
 *    testing of the renderer and collisions.
 *  - {@link GameWorld}: the infinite, seeded, streaming procedural maze shown in
 *    the actual game.
 *
 * The renderer depends only on this interface, so swapping between the test
 * world and the game world is a one-line change at launch.
 */
public interface World {
    /** Advance per-frame state (e.g. stream chunks around the player). */
    void update(double px, double pz);

    /** Every object to draw this frame (opaque geometry + light markers). */
    List<SceneObject> getRenderObjects();

    /** Objects the player's body collides with this frame. */
    List<SceneObject> getColliders();

    /**
     * Make the {@link RenderContext}'s lighting reflect the current world state.
     * Implementations should only mutate lights when something actually changed
     * (so baked faces are not needlessly invalidated every frame).
     */
    void syncLights(RenderContext ctx);

    /** A short multi-line description shown in the HUD. */
    String describe();
}
