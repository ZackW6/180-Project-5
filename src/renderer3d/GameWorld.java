package renderer3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Streaming, infinite, procedurally generated maze world (the actual game world).
 *
 * <p>GameWorld no longer knows the list of environment types. It owns a {@link Level}
 * recipe and a {@link WorldGenerator} built from it, and a {@link Decorator} that
 * furnishes each biome. Which chunks light up, what color the walls/floor are, how
 * dense the lamps are, and whether the level even has an exit are all read from the
 * {@code Level}. Swapping to a new themed level (e.g. service tunnels) is done by
 * handing GameWorld a different {@link Level} — see {@link TestWorld}.
 *
 * It keeps only the chunks within {@link #STREAM_RADIUS_CHUNKS} of the player
 * materialized as {@link Group}s. As the player walks, new chunks are generated
 * (deterministically from the seed) and far chunks are discarded, bounding memory to
 * a fixed window.
 *
 * Every chunk group carries its own subdivided floor {@link Plane} tile so that the
 * streaming lamps pool light on the ground around them. Chunk groups are static once
 * built, so they bake their shaded faces a single time and only re-bake when the set
 * of nearby lamps/exit-lights changes (see {@link #syncLights}).
 *
 * <p>If the level {@link Level#hasNextLevel() has an exit}, a fraction of chunks
 * also carry a glowing exit portal; when the player walks into one,
 * {@link #isExitReached()} flips and the {@link Renderer} advances the level.
 */
public class GameWorld implements World {
    /** Chunk radius kept loaded around the player (Chebyshev distance). */
    private static final int STREAM_RADIUS_CHUNKS = 4;
    /** How close (world units) the player must get to an exit to trigger it. */
    private static final double EXIT_TRIGGER_R = 1.7;

    private final WorldGenerator gen;
    private final Decorator decor;
    private final Level level;
    private final long seed;

    // Overhead surface. It is RE-CENTERED on the player every frame (see
    // update()) so the world always reads as infinite; a static ceiling that
    // only covers a fixed radius around the origin visibly ends after a few
    // hundred units and broke the illusion (especially in dark tunnels). The
    // floor is streamed per-chunk instead, so it can be lit locally.
    private final Box ceiling;

    // Ground filler that follows the player, exactly like the ceiling. The
    // streamed per-chunk floor tiles sit ABOVE it (y=0.0 vs y=-0.05) and are
    // what actually receive lamp light; this plane only exists so that, past
    // the edge of the loaded window, you still see floor instead of the void —
    // the real fix for "finding the edge of the level" down a long tunnel.
    private final Plane ground;

    // Animated water drops leaking from tunnel/sewer pipes. Each drop is a
    // top-level Box (NOT a child of its chunk Group) so moving it each frame
    // dirties only its own tiny bake, never the whole chunk's. The color is
    // deliberately near-white-cyan so the bead still reads clearly against the
    // dim (ambient ~0.50) cold tunnels of the lower levels — a pale blue got
    // washed out there and looked like "the water never drips."
    private static final int DRIP_COLOR = new java.awt.Color(205, 240, 255).getRGB();
    private static final double DRIP_SPEED = 3.2;   // fall speed (units/sec)
    private static final double DRIP_PAUSE = 0.5;   // seconds between drops

    // Color of the rare very-bright small-room light (warm white).
    private static final int BRIGHT_COLOR = new java.awt.Color(255, 250, 235).getRGB();
    private final Map<Long, List<Drop>> drops = new HashMap<>();

    // Animated campfires / burning debris (level 3 crypt). Each fire is a small
    // cluster of top-level rectangular-prism {@link Box} flame TONGUES (a hot
    // central column ringed by cooler side licks), NOT children of the chunk
    // Group, so flickering only re-bakes those few tiny prisms. Box half-extents
    // are fixed at construction, so each tongue's guttering comes from its own
    // COLOR lerp (cool red -> orange -> near-white) plus a vertical bob and a
    // slight lean; every tongue runs on a DETUNED phase so they flicker
    // independently rather than pulsing in lockstep. The fire's warm scene LIGHT,
    // by contrast, is a STATIC streamed light (see syncLights) so the whole maze
    // is not re-baked each frame — the walls stay lit but don't dance. That is
    // the deliberate performance trade-off behind making the flames feel alive.
    private static final int FLAME_LO   = new java.awt.Color(120, 28, 6).getRGB();   // cool red base
    private static final int FLAME_MID  = new java.awt.Color(232, 112, 24).getRGB(); // orange
    private static final int FLAME_HI   = new java.awt.Color(255, 236, 150).getRGB();// hot near-white
    private static final int FIRE_LIGHT = new java.awt.Color(255, 150, 70).getRGB();
    private final Map<Long, List<Fire>> fires = new HashMap<>();

    // Loaded chunks: key = packed (ccx,ccz), value = that chunk's Group.
    private final Map<Long, Group> loaded = new HashMap<>();
    // Per-loaded-chunk streaming lamp anchors (world x,z).
    private final Map<Long, double[]> lamps = new HashMap<>();
    // Per-loaded-chunk exit-portal anchors (world x,z), when the level has exits.
    private final Map<Long, double[]> exits = new HashMap<>();
    // Per-loaded-chunk "bright small room" anchors (world x,z) — rare strong lights.
    private final Map<Long, double[]> brights = new HashMap<>();

    // Reused lists handed to the renderer each frame (avoid per-frame alloc).
    private final List<SceneObject> renderList = new ArrayList<>();
    private final List<SceneObject> colliderList = new ArrayList<>();

    // Lighting sync state.
    private boolean lightsDirty = true;   // force a first sync
    private int litCount = -1;            // cheap change detector (lamps + exits)
    private long litXor = 0;              // order-independent set signature

    private int lastPcx, lastPcz;         // for HUD "here" biome
    private boolean exitReached = false;  // latches once the player hits an exit

    // Streaming resilience. A chunk that throws while building is skipped (an
    // empty floor is placed in its stead) instead of aborting the whole update
    // pass. Before this guard, a single exception propagated out of update() and
    // froze tick() + repaint() — the reported "frozen drips" + "box of no
    // generation" that still let the player move (movement runs first). These
    // counters are surfaced on the HUD so a real generation bug becomes visible.
    private int failedChunks = 0;
    private String lastBuildError = null;

    public GameWorld(long seed, Level level) {
        this.seed = seed;
        this.level = level;
        this.gen = new WorldGenerator(seed, level);
        this.decor = new Decorator(gen, level);

        double half = 600.0;                      // covers ~all realistic play
        double wallH = WorldGenerator.WALL_H;
        // Ceiling: bottom surface at y = wallH. Never hit (player Y is locked low).
        ceiling = new Box(0, wallH + 0.5, 0, half, 0.5, half, level.ceilingColor());
        // Ground filler (single big quad, cheap): just past the lit window's edge.
        ground = new Plane(0, -0.05, 0, 900.0, 900.0, 1,
                new java.awt.Color(level.floorColor()).darker().darker().getRGB());
    }

    public long getSeed() { return seed; }
    public Level getLevel() { return level; }

    /** Access the underlying generator (e.g. to find a spawn point). */
    public WorldGenerator getGenerator() { return gen; }

    /**
     * Called every frame with the player's world position. Loads any chunks now
     * within the streaming radius and unloads any that have drifted outside it
     * (with a one-chunk hysteresis margin so standing near a boundary does not
     * thrash load/unload). Also checks whether the player walked into an exit.
     */
    @Override
    public void update(double px, double pz) {
        int pcx = Math.floorDiv((int) Math.floor(px / WorldGenerator.CELL), WorldGenerator.CHUNK);
        int pcz = Math.floorDiv((int) Math.floor(pz / WorldGenerator.CELL), WorldGenerator.CHUNK);
        lastPcx = pcx; lastPcz = pcz;

        // Keep the ceiling AND the ground filler centered on the player so the
        // world never runs out in any direction (the reported "edge" was the
        // lit floor tiles ending while the ceiling already followed).
        ceiling.setPosition(px, WorldGenerator.WALL_H + 0.5, pz);
        ground.setPosition(px, -0.05, pz);

        // Load the window around the player.
        for (int dz = -STREAM_RADIUS_CHUNKS; dz <= STREAM_RADIUS_CHUNKS; dz++) {
            for (int dx = -STREAM_RADIUS_CHUNKS; dx <= STREAM_RADIUS_CHUNKS; dx++) {
                long key = pack(pcx + dx, pcz + dz);
                if (!loaded.containsKey(key)) {
                    loadChunk(pcx + dx, pcz + dz, key);
                    lightsDirty = true;                 // set changed
                }
            }
        }

        // Unload anything beyond the radius + margin.
        int unloadR = STREAM_RADIUS_CHUNKS + 1;
        List<Long> toRemove = null;
        for (Long kObj : loaded.keySet()) {
            long k = kObj;
            int cx = (int) (k >> 32);
            int cz = (int) k;
            if (Math.max(Math.abs(cx - pcx), Math.abs(cz - pcz)) > unloadR) {
                if (toRemove == null) toRemove = new ArrayList<>();
                toRemove.add(k);
            }
        }
        if (toRemove != null) {
            for (int i = 0; i < toRemove.size(); i++) {
                long k = toRemove.get(i);
                loaded.remove(k);
                drops.remove(k);
                if (fires.remove(k) != null) lightsDirty = true;
                if (lamps.remove(k) != null) lightsDirty = true;
                if (exits.remove(k) != null) lightsDirty = true;
                if (brights.remove(k) != null) lightsDirty = true;
                int cx = (int) (k >> 32), cz = (int) k;
                gen.forgetChunk(cx, cz);
            }
        }

        // Exit proximity trigger: if the player is near any loaded portal, latch.
        if (!exitReached && !exits.isEmpty()) {
            for (double[] e : exits.values()) {
                double dx = px - e[0], dz = pz - e[1];
                if (dx * dx + dz * dz <= EXIT_TRIGGER_R * EXIT_TRIGGER_R) {
                    exitReached = true;
                    break;
                }
            }
        }
    }

    /** Objects to draw this frame: the static ceiling plus every loaded chunk. */
    @Override
    public List<SceneObject> getRenderObjects() {
        renderList.clear();
        renderList.add(ceiling);
        renderList.add(ground);           // filler under the streamed floor tiles
        for (Group g : loaded.values()) renderList.add(g);
        for (List<Drop> ds : drops.values())
            for (Drop d : ds) renderList.add(d.box);
        for (List<Fire> fs : fires.values())
            for (Fire f : fs)
                for (Fire.Tongue tn : f.flames) renderList.add(tn.box);
        return renderList;
    }

    /** Advance every animated water drop this frame. */
    @Override
    public void tick(double dt) {
        if (drops.isEmpty() && fires.isEmpty()) return;
        fireTime += dt;
        for (List<Drop> ds : drops.values())
            for (Drop d : ds) d.advance(dt);
        for (List<Fire> fs : fires.values())
            for (Fire f : fs) f.advance(fireTime);
    }
    private double fireTime = 0.0;   // shared clock so different fires flicker together

    /**
     * Objects the player can collide with: the loaded chunk groups (walls + solid
     * props). The ceiling never blocks horizontal movement and each chunk's floor
     * tile is a collision-free {@link Plane}, so neither is queried here. The exit
     * portal is intentionally not a collider (walking INTO it triggers the level
     * change via the proximity check in {@link #update}).
     */
    @Override
    public List<SceneObject> getColliders() {
        colliderList.clear();
        for (Group g : loaded.values()) colliderList.add(g);
        // Animated drops are deliberately NOT colliders (they are tiny and moving).
        return colliderList;
    }

    /**
     * Reflect the currently-streamed lamps and exit portals into the render
     * context's light set, but only rebuild when the set actually changed. That
     * keeps baked faces valid for long stretches and only forces a one-time
     * re-bake when crossing into/out of coverage.
     */
    @Override
    public void syncLights(RenderContext ctx) {
        int count = lamps.size() + exits.size() + brights.size();
        for (List<Fire> fs : fires.values()) count += fs.size();
        long xor = 0;
        for (double[] a : lamps.values()) xor ^= sig(a);
        for (double[] a : exits.values()) xor ^= sig(a) ^ 0x9E37L;
        for (double[] a : brights.values()) xor ^= sig(a) ^ 0x5B03L;
        for (List<Fire> fs : fires.values()) for (Fire f : fs) xor ^= sig(new double[]{f.x, f.z}) ^ 0xF137L;
        if (!lightsDirty && count == litCount && xor == litXor) return;

        litCount = count;
        litXor = xor;
        lightsDirty = false;

        ctx.clearLights();                 // back to a known base (default overhead)
        ctx.setAmbient(level.ambient());
        double lampY = level.lampHeight();
        for (double[] a : lamps.values()) {
            ctx.addLight(a[0], lampY, a[1], level.lampRange(), level.lampIntensity(), level.lampColor());
        }
        // Each exit portal casts its own bright, colored light so it reads as a beacon.
        double exitY = 1.4;
        for (double[] e : exits.values()) {
            ctx.addLight(e[0], exitY, e[1], 14.0, 1.8, level.exitColor());
        }
        // The rare "bright room": a strong, tight white light that floods a nook.
        double brightY = 1.9;
        for (double[] b : brights.values()) {
            ctx.addLight(b[0], brightY, b[1], 9.5, 2.6, BRIGHT_COLOR);
        }
        // Each fire is a STATIC warm light (constant intensity): its flicker lives in
        // the flame geometry (see Fire.advance), not here, precisely so animating the
        // fire does NOT force the entire streamed maze to re-bake every frame.
        for (List<Fire> fs : fires.values()) {
            for (Fire f : fs) {
                ctx.addLight(f.x, 0.7 * f.scale, f.z, 11.0 * f.scale, 1.5, FIRE_LIGHT);
            }
        }
    }

    @Override
    public String levelName() { return level.name(); }

    @Override
    public boolean isExitReached() { return exitReached; }

    @Override
    public String describe() {
        Biome b = gen.biomeAt(lastPcx, lastPcz);
        String extra = level.hasNextLevel() ? "" : "  (final level)";
        String line = String.format("%s%nChunks=%d lamps=%d exits=%d here=%s%s",
                level.name(), loaded.size(), lamps.size(), exits.size(), b.label(), extra);
        if (failedChunks > 0) {
            // Make a generation fault visible on the HUD instead of silently freezing.
            line += String.format("%n[!] %d chunk(s) failed to build: %s",
                    failedChunks, lastBuildError);
        }
        return line;
    }

    /**
     * Stream in one chunk. Every generator/anchor call that could conceivably throw
     * runs inside the try, and on failure we still place a bare floor tile for the
     * chunk so the player never falls into an un-rendered "hole" of no generation.
     * This is the resilience that keeps the frame loop (tick + repaint) alive even
     * if one chunk is bad — the previously-reported freeze symptom.
     */
    private void loadChunk(int ccx, int ccz, long key) {
        try {
            double[] anchor = gen.lampAnchorFor(ccx, ccz);
            if (anchor != null) lamps.put(key, anchor);   // before buildChunk reads it
            double[] ex = gen.exitAnchorFor(ccx, ccz);
            if (ex != null) exits.put(key, ex);
            double[] br = gen.brightAnchorsFor(ccx, ccz);
            if (br != null) brights.put(key, br);
            double[] dr = gen.dripAnchorsFor(ccx, ccz);
            if (dr.length > 0) {
                List<Drop> list = new ArrayList<>();
                for (int i = 0; i + 3 < dr.length; i += 4)
                    list.add(new Drop(dr[i], dr[i + 1], dr[i + 2], dr[i + 3]));
                drops.put(key, list);
            }
            // Animated burning-debris fires: the static logs are built by the
            // decorator (during buildChunk below); here we own the flickering flame
            // as top-level shapes + a fixed warm light anchor.
            double[] fr = gen.fireAnchorsFor(ccx, ccz);
            if (fr.length > 0) {
                List<Fire> list = new ArrayList<>();
                for (int i = 0; i + 3 < fr.length; i += 4)
                    list.add(new Fire(fr[i], fr[i + 1], fr[i + 2], fr[i + 3]));
                fires.put(key, list);
                lightsDirty = true;                 // fires add scene lights
            }
            loaded.put(key, buildChunk(ccx, ccz));
        } catch (RuntimeException err) {
            failedChunks++;
            lastBuildError = "chunk " + ccx + "," + ccz + ": "
                    + err.getClass().getSimpleName() + " " + err.getMessage();
            System.err.println("GameWorld: skipping bad " + lastBuildError);
            err.printStackTrace();
            // Drop any partial state for this key, then place a bare walkable floor
            // so the player can cross the gap instead of getting stuck in the void.
            drops.remove(key);
            fires.remove(key);
            lamps.remove(key);
            exits.remove(key);
            brights.remove(key);
            loaded.put(key, bareFloor(ccx, ccz));
        }
    }

    /** A minimal lit floor tile with no walls/props, used to bridge a failed chunk. */
    private Group bareFloor(int ccx, int ccz) {
        double span = WorldGenerator.CHUNK * WorldGenerator.CELL;
        Group g = new Group(ccx * span, 0, ccz * span);
        g.add(new Plane(span / 2.0, 0.0, span / 2.0, span, span,
                1, level.floorColor()));
        return g;
    }

    /**
     * Anti-void safety net. If the player somehow ends up outside the loaded chunk
     * window (e.g. standing where a chunk failed to build), gently pull them back to
     * the nearest loaded chunk center so they cannot wander into an empty region.
     * Returns the (possibly adjusted) {x, z}.
     */
    public double[] clampToLoaded(double px, double pz) {
        if (loaded.isEmpty()) return new double[]{px, pz};
        int span = WorldGenerator.CHUNK;
        int pcx = Math.floorDiv((int) Math.floor(px / WorldGenerator.CELL), span);
        int pcz = Math.floorDiv((int) Math.floor(pz / WorldGenerator.CELL), span);
        if (loaded.containsKey(pack(pcx, pcz))) return new double[]{px, pz};
        // Nearest loaded chunk center within the streaming radius.
        double bestD2 = Double.MAX_VALUE;
        double bx = px, bz = pz;
        for (Long k : loaded.keySet()) {
            long kk = k;
            int cx = (int) (kk >> 32);
            int cz = (int) kk;
            double ccxWorld = (cx + 0.5) * span * WorldGenerator.CELL;
            double cczWorld = (cz + 0.5) * span * WorldGenerator.CELL;
            double dx = ccxWorld - px, dz = cczWorld - pz;
            double d2 = dx * dx + dz * dz;
            if (d2 < bestD2) { bestD2 = d2; bx = ccxWorld; bz = cczWorld; }
        }
        return new double[]{bx, bz};
    }

    /** Number of chunks that failed to build this session (HUD diagnostic). */
    public int getFailedChunks() { return failedChunks; }

    /** --- Chunk construction ------------------------------------------------ */

    /**
     * Build one chunk as a Group: its lit floor tile, its wall columns, the biome's
     * props (via the decorator), the glowing lamp post, and the exit portal if this
     * chunk carries one. The Group sits at the chunk's world origin and children are
     * in local space, so the whole chunk is one SceneObject.
     */
    private Group buildChunk(int ccx, int ccz) {
        double c = WorldGenerator.CELL;
        double wallH = WorldGenerator.WALL_H;
        double span = WorldGenerator.CHUNK * c;
        Group g = new Group(ccx * span, 0, ccz * span);

        // Lit floor tile: one flat cell per maze cell so nearby lamps pool light.
        g.add(new Plane(span / 2.0, 0.0, span / 2.0, span, span,
                WorldGenerator.CHUNK, level.floorColor()));

        for (int lz = 0; lz < WorldGenerator.CHUNK; lz++) {
            for (int lx = 0; lx < WorldGenerator.CHUNK; lx++) {
                int gx = ccx * WorldGenerator.CHUNK + lx;
                int gz = ccz * WorldGenerator.CHUNK + lz;
                if (!gen.isSolid(gx, gz)) continue;
                Box wall = new Box((lx + 0.5) * c, wallH / 2.0, (lz + 0.5) * c,
                        c / 2.0, wallH / 2.0, c / 2.0, gen.wallColorRGB(gx, gz));
                g.add(wall);
            }
        }

        // Biome-specific props (houses, trees, pipes, ...), deterministic per chunk.
        decor.decorate(g, ccx, ccz);

        // Streaming lamp post, if this chunk carries one.
        double[] anchor = lamps.get(pack(ccx, ccz));
        if (anchor != null) {
            addLampPost(g, anchor[0] - g.getX(), anchor[1] - g.getZ(), wallH);
        }

        // Level-exit portal, if this chunk carries one.
        double[] ex = exits.get(pack(ccx, ccz));
        if (ex != null) {
            addExitBeacon(g, ex[0] - g.getX(), ex[1] - g.getZ(), wallH);
        }
        return g;
    }

    /** A slim post with a small glowing head that matches the streaming lamp. */
    private void addLampPost(Group g, double lx, double lz, double wallH) {
        int color = level.lampColor();
        g.add(new Box(lx, wallH * 0.35, lz, 0.06, wallH * 0.35, 0.06, new java.awt.Color(52, 54, 62).getRGB()));
        g.add(new Box(lx, level.lampHeight(), lz, 0.16, 0.10, 0.16, new java.awt.Color(52, 54, 62).getRGB()));
        // Marker only (range/intensity 0): the real light is the streamed one in syncLights.
        g.add(new LightSource(lx, level.lampHeight() - 0.2, lz, 0.14, color)
                .setRange(0).setIntensity(0));
    }

    /**
     * The glowing exit to the next level: a ring of base light plus a bright,
     * gently tapered pillar and an open cube of light. It IS a light source (its
     * real light is streamed in {@link #syncLights}); walking into it triggers the
     * transition (see the proximity check in {@link #update}).
     */
    private void addExitBeacon(Group g, double lx, double lz, double wallH) {
        int col = level.exitColor();
        java.awt.Color hc = new java.awt.Color(col);
        // Glowing floor ring.
        g.add(new Plane(lx, 0.06, lz, WorldGenerator.CELL * 1.5, WorldGenerator.CELL * 1.5, 3,
                hc.darker().getRGB()));
        // Four slim corner posts to frame it.
        double off = WorldGenerator.CELL * 0.5;
        int post = new java.awt.Color(50, 52, 58).getRGB();
        g.add(new Box(lx - off, 1.0, lz - off, 0.12, 1.0, 0.12, post));
        g.add(new Box(lx + off, 1.0, lz - off, 0.12, 1.0, 0.12, post));
        g.add(new Box(lx - off, 1.0, lz + off, 0.12, 1.0, 0.12, post));
        g.add(new Box(lx + off, 1.0, lz + off, 0.12, 1.0, 0.12, post));
        // The luminous core: a stack of bright boxes rising to a marker light.
        g.add(new Box(lx, 0.7, lz, 0.5, 0.7, 0.5, hc.darker().darker().getRGB()));
        g.add(new Box(lx, 1.6, lz, 0.34, 0.4, 0.34, hc.getRGB()));
        g.add(new LightSource(lx, 2.2, lz, 0.4, hc.brighter().brighter().getRGB())
                .setRange(0).setIntensity(0));
    }

    // --- Small helpers -----------------------------------------------------

    private static long sig(double[] a) {
        return (long) (a[0] * 131.0) * 1_000_003L + (long) (a[1] * 131.0);
    }

    private static long pack(int ccx, int ccz) {
        return ((long) ccx << 32) ^ (ccz & 0xFFFFFFFFL);
    }

    // --- Animated water drop ----------------------------------------------

    /**
     * One falling water drop under a leaking pipe. It free-falls from the pipe
     * height to just above the floor, then pauses (a new drop "forms") before
     * falling again. Owning the Box at the top level means only this tiny
     * object's baked faces are rebuilt each frame, not the whole chunk's.
     */
    private static final class Drop {
        final Box box;
        final double x, z, topY;
        double y;
        double wait;
        Drop(double x, double z, double topY, double phase) {
            this.x = x; this.z = z; this.topY = topY;
            // Desync drops so they don't all fall in lockstep.
            this.y = topY - phase * (topY - 0.15);
            // A small bright falling bead (the size the player prefers).
            this.box = new Box(x, this.y, z, 0.05, 0.07, 0.05, DRIP_COLOR);
        }
        void advance(double dt) {
            if (wait > 0.0) {           // a drop is forming back at the pipe
                wait -= dt;
                box.setPosition(x, topY, z);
                return;
            }
            y -= DRIP_SPEED * dt;
            if (y <= 0.15) {            // landed: restart the cycle
                y = topY;
                wait = DRIP_PAUSE;
                box.setPosition(x, topY, z);
            } else {
                box.setPosition(x, y, z);
            }
        }
    }

    // --- Animated campfire / burning debris --------------------------------

    /**
     * One flickering fire built from a small cluster of rectangular-prism
     * {@link Box} flame tongues (a hot central column surrounded by cooler side
     * licks). All tongues are top-level shapes owned by GameWorld (NOT children
     * of a chunk Group) so animating them re-bakes only those few tiny prisms.
     * {@link Box} half-extents are fixed at construction, so each tongue's
     * guttering is expressed through its own COLOR lerp plus a vertical bob and
     * a slight lean; every tongue runs on a DETUNED phase so the flames flicker
     * independently instead of pulsing in lockstep. The fire's warm scene light
     * stays STATIC (added once in {@link #syncLights}) so the maze walls don't
     * re-bake each frame.
     */
    private static final class Fire {
        // One flame tongue: a rectangular prism plus the fixed geometry and the
        // per-tongue detune factors/phase needed to animate it from the shared
        // clock. Kept parallel to the flames[] array.
        private static final class Tongue {
            final Box box;
            final double baseX, baseZ; // resting footprint center on the floor
            final double baseY;        // resting vertical center of this prism
            final double bobAmt;       // how far it rises as it brightens
            final double lean;         // max tilt (radians) at full brightness
            final double rate1, rate2; // two detuned flicker frequencies
            final double phase;        // per-tongue phase offset (desync)
            Tongue(Box box, double baseX, double baseZ, double baseY,
                   double bobAmt, double lean, double rate1, double rate2,
                   double phase) {
                this.box = box; this.baseX = baseX; this.baseZ = baseZ;
                this.baseY = baseY; this.bobAmt = bobAmt; this.lean = lean;
                this.rate1 = rate1; this.rate2 = rate2; this.phase = phase;
            }
        }
        final Tongue[] flames;
        final double x, z, scale, phase;
        Fire(double x, double z, double scale, double phase) {
            this.x = x; this.z = z; this.scale = scale; this.phase = phase;
            // A hot central column plus five shorter side licks arranged around
            // it, so each fire reads as several independent flames. The center
            // is taller and brighter (higher hue range), the sides cooler.
            // Layout is in unscaled units, multiplied by scale at construction.
            //      {dx,  dz,  hx,  hz,  top, lean, rate1, rate2}
            final double[][] L = {
                { 0.00,  0.00, 0.17, 0.17, 0.62, 0.14,  7.1, 11.3 }, // core
                { 0.20,  0.05, 0.11, 0.11, 0.40, 0.34,  9.7,  5.3 },
                {-0.18,  0.12, 0.10, 0.10, 0.36, 0.30,  8.3, 12.9 },
                { 0.06, -0.20, 0.10, 0.10, 0.44, 0.32, 10.9,  6.7 },
                {-0.08,-0.16, 0.09, 0.09, 0.32, 0.28,  6.1,  9.1 },
                { 0.16,  0.18, 0.09, 0.09, 0.38, 0.30, 12.1,  7.7 },
            };
            int n = L.length;
            this.flames = new Tongue[n];
            for (int i = 0; i < n; i++) {
                double dx = L[i][0] * scale, dz = L[i][1] * scale;
                double hx = L[i][2] * scale, hz = L[i][3] * scale;
                double top = L[i][4] * scale;
                double hy = top * 0.5;               // prism spans ~0..top
                double baseY = 0.06 * scale + hy;    // sit just above the logs
                double lean = L[i][5];
                double r1 = L[i][6], r2 = L[i][7];
                double ph = phase * 6.2832 + i * 1.9; // desync each tongue
                Box b = new Box(x + dx, baseY, z + dz, hx, hy, hz, FLAME_MID);
                flames[i] = new Tongue(b, x + dx, z + dz, baseY,
                        0.10 * scale, lean, r1, r2, ph);
            }
        }
        void advance(double t) {
            for (int i = 0; i < flames.length; i++) {
                Tongue f = flames[i];
                // Irregular flicker in [0,1] from two detuned sines, per tongue.
                double s = 0.5 + 0.5 * Math.sin(t * f.rate1 + f.phase)
                                * Math.sin(t * f.rate2 + f.phase * 0.5);
                if (s < 0.0) s = 0.0; else if (s > 1.0) s = 1.0;
                // Color: the taller the flame, the hotter it burns — center (top
                // column) reaches the near-white hue, side licks stay orange/red.
                double hot = (i == 0) ? 0.55 + 0.45 * s : 0.30 + 0.55 * s;
                f.box.setColor(fireColor(hot));
                // Bob up as it brightens and lean a little; the center stays
                // upright, the side licks wobble outward.
                f.box.setPosition(f.baseX, f.baseY + f.bobAmt * s, f.baseZ);
                double tilt = f.lean * (s - 0.5);
                f.box.setRotation(tilt, 0.0, tilt * 0.6);
            }
        }
        // Map a normalized heat [0,1] through the three-stop ramp LO->MID->HI.
        private static int fireColor(double heat) {
            return (heat < 0.5)
                ? lerpColor(FLAME_LO, FLAME_MID, heat * 2.0)
                : lerpColor(FLAME_MID, FLAME_HI, (heat - 0.5) * 2.0);
        }
        private static int lerpColor(int a, int b, double t) {
            int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
            int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
            int r = (int) (ar + (br - ar) * t);
            int g = (int) (ag + (bg - ag) * t);
            int bl = (int) (ab + (bb - ab) * t);
            return (r << 16) | (g << 8) | bl;
        }
    }
}
