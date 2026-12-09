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

    /**
     * Advance any time-based animation (default: nothing). Worlds that have
     * moving parts — like {@link GameWorld}'s dripping water — update their
     * animated props here. Called by the {@link Renderer} once per frame with
     * the frame's delta time, after {@link #update}.
     */
    default void tick(double dt) { }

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

    /** Human-readable name of the level this world represents (shown in the HUD). */
    default String levelName() { return "World"; }

    /**
     * True once the player has reached this world's exit (if it has one). The
     * {@link Renderer} polls this each frame and, when it flips, swaps in the
     * next level. Worlds without an exit always return false.
     */
    default boolean isExitReached() { return false; }

    /**
     * Anti-void safety net: if the player is outside the loaded region, return a
     * corrected {x, z} to pull them back inside; otherwise return them unchanged.
     * Streaming worlds (e.g. {@link GameWorld}) override this; static worlds keep
     * the default no-op.
     */
    default double[] clampToLoaded(double px, double pz) {
        return new double[]{px, pz};
    }
}
