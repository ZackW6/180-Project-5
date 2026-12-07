package renderer3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Streaming, infinite, procedurally generated maze world (the actual game world).
 *
 * It owns a {@link WorldGenerator} and keeps only the chunks within
 * {@link #STREAM_RADIUS_CHUNKS} of the player materialized as {@link Group}s. As
 * the player walks, new chunks are generated (from the seed, so they match exactly
 * what the same seed produces anywhere) and far chunks are discarded, bounding
 * memory to a fixed window around the player.
 *
 * Every chunk group carries its own subdivided floor {@link Plane} tile so that the
 * streaming lamps pool light on the ground around them (a single giant floor face
 * would only ever be lit from one centroid and stay flat/dark far from origin). The
 * ceiling stays one large static box because it is above the lamps and reads fine
 * dark. Chunk groups are static once built, so they bake their shaded faces a single
 * time and then only get projected per frame; a face only re-bakes when the set of
 * nearby lamps changes (see {@link #syncLights}).
 */
public class GameWorld implements World {
    /** Chunk radius kept loaded around the player (Chebyshev distance). */
    private static final int STREAM_RADIUS_CHUNKS = 2;

    private final WorldGenerator gen;
    private final long seed;

    // Static overhead surface (huge, so it reads as infinite). The floor is
    // streamed per-chunk instead, so it can be lit locally.
    private final Box ceiling;

    // Loaded chunks: key = packed (ccx,ccz), value = that chunk's Group.
    private final Map<Long, Group> loaded = new HashMap<>();
    // Per-loaded-chunk lamp anchors (world x,z) for the active light set.
    private final Map<Long, double[]> lamps = new HashMap<>();

    // Reused lists handed to the renderer each frame (avoid per-frame alloc).
    private final List<SceneObject> renderList = new ArrayList<>();
    private final List<SceneObject> colliderList = new ArrayList<>();

    // Lighting sync state.
    private boolean lightsDirty = true;   // force a first sync
    private int litChunkCount = -1;       // cheap change detector
    private long litChunkXor = 0;         // order-independent set signature

    // Shared palette.
    private static final int LAMP_RGB = new Color(255, 214, 150).getRGB();
    private static final int ASPHALT  = new Color(46, 46, 52).getRGB();
    private static final int ROADLINE = new Color(206, 186, 92).getRGB();
    private static final int WALK     = new Color(152, 152, 158).getRGB();
    private static final int HEDGE    = new Color(52, 54, 62).getRGB();
    private static final int TRUNK    = new Color(92, 64, 44).getRGB();
    private static final int WATER    = new Color(50, 96, 150).getRGB();

    private int lastPcx, lastPcz;         // for HUD "here" feature

    public GameWorld(long seed) {
        this.seed = seed;
        this.gen = new WorldGenerator(seed);

        double half = 600.0;                      // covers ~all realistic play
        double wallH = WorldGenerator.WALL_H;
        // Ceiling: bottom surface at y = wallH. Never hit (player Y is locked low).
        ceiling = new Box(0, wallH + 0.5, 0, half, 0.5, half, gen.ceilingColorRGB());
    }

    public long getSeed() { return seed; }

    /** Access the underlying generator (e.g. to find a spawn point). */
    public WorldGenerator getGenerator() { return gen; }

    /**
     * Called every frame with the player's world position. Loads any chunks now
     * within the streaming radius and unloads any that have drifted outside it
     * (with a one-chunk hysteresis margin so standing near a boundary does not
     * thrash load/unload).
     */
    @Override
    public void update(double px, double pz) {
        int pcx = Math.floorDiv((int) Math.floor(px / WorldGenerator.CELL), WorldGenerator.CHUNK);
        int pcz = Math.floorDiv((int) Math.floor(pz / WorldGenerator.CELL), WorldGenerator.CHUNK);
        lastPcx = pcx; lastPcz = pcz;

        // Load the window around the player.
        for (int dz = -STREAM_RADIUS_CHUNKS; dz <= STREAM_RADIUS_CHUNKS; dz++) {
            for (int dx = -STREAM_RADIUS_CHUNKS; dx <= STREAM_RADIUS_CHUNKS; dx++) {
                long key = pack(pcx + dx, pcz + dz);
                if (!loaded.containsKey(key)) {
                    double[] anchor = gen.lampAnchorFor(pcx + dx, pcz + dz);
                    if (anchor != null) lamps.put(key, anchor);   // before buildChunk reads it
                    loaded.put(key, buildChunk(pcx + dx, pcz + dz));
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
                if (lamps.remove(k) != null) lightsDirty = true;
                int cx = (int) (k >> 32), cz = (int) k;
                gen.forgetChunk(cx, cz);
            }
        }
    }

    /** Objects to draw this frame: the static ceiling plus every loaded chunk. */
    @Override
    public List<SceneObject> getRenderObjects() {
        renderList.clear();
        renderList.add(ceiling);
        for (Group g : loaded.values()) renderList.add(g);
        return renderList;
    }

    /**
     * Objects the player can collide with: the loaded chunk groups (walls + solid
     * props). The ceiling never blocks horizontal movement and each chunk's floor
     * tile is a collision-free {@link Plane}, so neither is queried here.
     */
    @Override
    public List<SceneObject> getColliders() {
        colliderList.clear();
        for (Group g : loaded.values()) colliderList.add(g);
        return colliderList;
    }

    /**
     * Reflect the currently-streamed lamps into the render context's light set,
     * but only rebuild when the set of nearby lit chunks actually changed. That
     * keeps baked faces valid for long stretches (walking inside one lit area)
     * and only forces a one-time re-bake when crossing into/out of lamp coverage.
     */
    @Override
    public void syncLights(RenderContext ctx) {
        int count = lamps.size();
        long xor = 0;
        for (double[] a : lamps.values()) {
            xor ^= (long) (a[0] * 131.0) * 1_000_003L + (long) (a[1] * 131.0);
        }
        if (!lightsDirty && count == litChunkCount && xor == litChunkXor) return;

        litChunkCount = count;
        litChunkXor = xor;
        lightsDirty = false;

        ctx.clearLights();                 // back to a known base (default overhead)
        ctx.setAmbient(0.60);              // keep un-lit corridors readable
        double lampY = WorldGenerator.WALL_H - 0.6;
        for (double[] a : lamps.values()) {
            ctx.addLight(a[0], lampY, a[1], 15.0, 1.2, LAMP_RGB);
        }
    }

    @Override
    public String describe() {
        int f = gen.featureAt(lastPcx, lastPcz);
        return String.format("GameWorld  seed=%d  chunks=%d  lamps=%d  here=%s",
                seed, loaded.size(), lamps.size(), WorldGenerator.featureName(f));
    }

    // --- Chunk construction ------------------------------------------------

    /**
     * Build one chunk as a Group: its lit floor tile, its wall columns, then
     * feature props. The Group sits at the chunk's world origin and children are in
     * local space, so the whole chunk is one SceneObject that forwards collision
     * and baked faces to children automatically.
     */
    private Group buildChunk(int ccx, int ccz) {
        double c = WorldGenerator.CELL;
        double wallH = WorldGenerator.WALL_H;
        double span = WorldGenerator.CHUNK * c;
        Group g = new Group(ccx * span, 0, ccz * span);

        // Lit floor tile: one flat cell per maze cell so nearby lamps pool light.
        g.add(new Plane(span / 2.0, 0.0, span / 2.0, span, span,
                WorldGenerator.CHUNK, gen.floorColorRGB()));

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

        // Feature-specific props, added in local chunk space.
        addProps(g, ccx, ccz, c, wallH);
        return g;
    }

    /**
     * Drop in readable props so features are distinct and discoverable, plus the
     * glowing lamp post wherever the chunk carries a streaming light.
     */
    private void addProps(Group g, int ccx, int ccz, double c, double wallH) {
        int feature = gen.featureAt(ccx, ccz);

        if (feature == WorldGenerator.F_NEIGHBORHOOD) {
            addNeighborhood(g, ccx, ccz, c);
        } else if (feature == WorldGenerator.F_PARK) {
            addPark(g, ccx, ccz, c);
        } else if (feature == WorldGenerator.F_PLAZA || feature == WorldGenerator.F_PILLARS) {
            addPlazaMarker(g, ccx, ccz, c, wallH);
        }

        // Lamp post wherever this chunk carries a streaming lamp.
        double[] anchor = lamps.get(pack(ccx, ccz));
        if (anchor != null) {
            double lx = anchor[0] - g.getX();
            double lz = anchor[1] - g.getZ();
            addLampPost(g, lx, lz, c, wallH);
        }
    }

    /** A slim post with a small glowing head that matches the streaming lamp. */
    private void addLampPost(Group g, double lx, double lz, double c, double wallH) {
        g.add(new Box(lx, wallH * 0.35, lz, 0.06, wallH * 0.35, 0.06, HEDGE));
        g.add(new Box(lx, wallH - 0.55, lz, 0.16, 0.10, 0.16, HEDGE));
        g.add(new LightSource(lx, wallH - 0.75, lz, 0.14, LAMP_RGB)
                .setRange(0).setIntensity(0));
    }

    /** A low glowing fountain-ish block in the middle of plaza/pillar rooms. */
    private void addPlazaMarker(Group g, int ccx, int ccz, double c, double wallH) {
        int[][] cand = { {WorldGenerator.MID, WorldGenerator.MID} };
        for (int[] cell : cand) {
            if (solidAt(ccx, ccz, cell[0], cell[1])) continue;
            double lx = (cell[0] + 0.5) * c, lz = (cell[1] + 0.5) * c;
            int stone = new Color(120, 118, 110).getRGB();
            g.add(new Box(lx, 0.22, lz, c * 0.5, 0.22, c * 0.5, stone));
            g.add(new Box(lx, 0.5, lz, c * 0.28, 0.28, c * 0.28, WATER));
            g.add(new LightSource(lx, 0.9, lz, 0.12, new Color(180, 220, 255).getRGB())
                    .setRange(0).setIntensity(0));
            return;
        }
    }

    // --- Neighborhood: roads + sidewalks + houses + streetlamps ------------

    /**
     * Lay an asphalt road along the two cleared street lines with dashed center
     * lines, concrete sidewalks beside them, small houses in open blocks, and a
     * pair of short streetlamps at the crossing. All in local chunk space.
     */
    private void addNeighborhood(Group g, int ccx, int ccz, double c) {
        int[] st = gen.neighborhoodStreets(ccx, ccz);
        int streetZ = st[0];   // horizontal street: constant local row z = streetZ
        int streetX = st[1];   // vertical street: constant local col x = streetX

        // Asphalt decals on each open street cell (thin, just above the floor).
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            if (!solidAt(ccx, ccz, i, streetZ)) roadDecal(g, i, streetZ, c, true);
            if (!solidAt(ccx, ccz, streetX, i)) roadDecal(g, streetX, i, c, false);
        }

        // Dashed center line down the longer street.
        int midX = WorldGenerator.MID, midZ = WorldGenerator.MID;
        if (!solidAt(ccx, ccz, midX, streetZ)) {
            for (int i = 1; i < WorldGenerator.CHUNK - 1; i += 2)
                if (!solidAt(ccx, ccz, i, streetZ))
                    dash(g, i, streetZ, c, true);
        }
        if (!solidAt(ccx, ccz, streetX, midZ)) {
            for (int i = 1; i < WorldGenerator.CHUNK - 1; i += 2)
                if (!solidAt(ccx, ccz, streetX, i))
                    dash(g, streetX, i, c, false);
        }

        // Sidewalk slabs beside the horizontal street (cells one row off), and
        // beside the vertical street (cells one column off) where they're open.
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            if (!solidAt(ccx, ccz, i, streetZ - 1)) walkDecal(g, i, streetZ - 1, c);
            if (!solidAt(ccx, ccz, i, streetZ + 1)) walkDecal(g, i, streetZ + 1, c);
        }

        // Houses: fit up to three small houses into open 2x2 blocks near the streets.
        int placed = 0;
        int[][] spots = {
            {streetX + 1, streetZ + 1}, {streetX - 1, streetZ - 1},
            {streetX + 1, streetZ - 1}, {streetX - 1, streetZ + 1},
            {2, 2}, {WorldGenerator.CHUNK - 3, 2}, {2, WorldGenerator.CHUNK - 3}
        };
        for (int[] sp : spots) {
            if (placed >= 3) break;
            if (sp[0] < 1 || sp[1] < 1 || sp[0] > WorldGenerator.CHUNK - 2 || sp[1] > WorldGenerator.CHUNK - 2)
                continue;
            // Need a 2x2 open footprint centered roughly on the spot.
            int cx = sp[0], cz = sp[1];
            if (solidAt(ccx, ccz, cx, cz) || solidAt(ccx, ccz, cx + 1, cz)
                    || solidAt(ccx, ccz, cx, cz + 1) || solidAt(ccx, ccz, cx + 1, cz + 1))
                continue;
            double bx = (cx + 1.0) * c, bz = (cz + 1.0) * c;   // local center of 2x2
            if (overlapsStreet(cx, cz, streetX, streetZ)) continue;
            house(g, bx, bz, c);
            placed++;
        }

        // Two streetlamps flanking the crossing (short, so they clear the ceiling).
        if (!solidAt(ccx, ccz, streetX, streetZ)) {
            double[] a1 = worldOpenNear(ccx, ccz, streetX - 1, streetZ, c);
            double[] a2 = worldOpenNear(ccx, ccz, streetX, streetZ - 1, c);
            if (a1 != null) addLampPost(g, a1[0] - g.getX(), a1[1] - g.getZ(), c, WorldGenerator.WALL_H);
            if (a2 != null) addLampPost(g, a2[0] - g.getX(), a2[1] - g.getZ(), c, WorldGenerator.WALL_H);
        }
    }

    /** True if a footprint at cell (cx,cz) would sit on a street line. */
    private boolean overlapsStreet(int cx, int cz, int streetX, int streetZ) {
        return cx == streetX || cz == streetZ || (cx + 1) == streetX || (cz + 1) == streetZ;
    }

    private void roadDecal(Group g, int lx, int lz, double c, boolean horiz) {
        double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
        double w = horiz ? c : c * 0.66;
        double d = horiz ? c * 0.66 : c;
        g.add(new Plane(x, 0.02, z, w, d, 1, ASPHALT));
    }

    private void dash(Group g, int lx, int lz, double c, boolean horiz) {
        double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
        if (horiz) g.add(new Plane(x, 0.03, z, c * 0.42, c * 0.10, 1, ROADLINE));
        else       g.add(new Plane(x, 0.03, z, c * 0.10, c * 0.42, 1, ROADLINE));
    }

    private void walkDecal(Group g, int lx, int lz, double c) {
        double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
        g.add(new Plane(x, 0.05, z, c * 0.9, c * 0.9, 1, WALK));
    }

    /** Compact house sized to fit beneath the low maze ceiling. */
    private void house(Group g, double bx, double bz, double c) {
        int wall = new Color(150, 112, 90).getRGB();
        int roof = new Color(96, 58, 48).getRGB();
        double hw = c * 0.82, hd = c * 0.82;   // half extents -> ~2 cells footprint
        double wh = 1.55, rh = 0.95;           // wall + roof, top < 3.0 ceiling
        g.add(new Box(bx, wh / 2.0, bz, hw, wh / 2.0, hd, wall));
        g.add(new Pyramid(bx, wh + rh / 2.0, bz, Math.max(hw, hd) + 0.15, rh, roof));
        // Door + a window on the +Z face for a lived-in look.
        double front = bz + hd + 0.02;
        g.add(new Box(bx, 0.55, front, 0.32, 0.55, 0.04, new Color(70, 46, 30).getRGB()));
        g.add(new Box(bx - hw * 0.55, 1.0, front, 0.28, 0.28, 0.03,
                new Color(150, 210, 240).getRGB()));
    }

    // --- Park: trees + pond + benches --------------------------------------

    /**
     * Scatter simple trees (trunk + canopy), a pond, and a bench across the open
     * park interior. Everything stays below the ceiling and small trees double as
     * gentle obstacles (their trunk box collides).
     */
    private void addPark(Group g, int ccx, int ccz, double c) {
        Random rng = gen.chunkRandom(ccx, ccz);
        int trees = 6 + rng.nextInt(6);
        int planted = 0, tries = 0;
        while (planted < trees && tries++ < 60) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            if (lx == WorldGenerator.MID || lz == WorldGenerator.MID) continue; // keep doors/cross clear
            double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
            tree(g, x, z, rng);
            planted++;
        }

        // Pond: a flat blue patch in a clear corner block, if open.
        int px = 2, pz = 2;
        if (!solidAt(ccx, ccz, px, pz) && !solidAt(ccx, ccz, px + 1, pz)
                && !solidAt(ccx, ccz, px, pz + 1) && !solidAt(ccx, ccz, px + 1, pz + 1)) {
            double x = (px + 1.0) * c, z = (pz + 1.0) * c;
            g.add(new Plane(x, 0.02, z, c * 1.8, c * 1.4, 3, WATER));
            // stone rim
            int stone = new Color(120, 118, 110).getRGB();
            g.add(new Box(x, 0.06, z - c * 0.75, c * 1.0, 0.06, 0.14, stone));
            g.add(new Box(x, 0.06, z + c * 0.75, c * 1.0, 0.06, 0.14, stone));
        }

        // A couple of benches near the center cross (simple box assemblies).
        int[] bx = { WorldGenerator.MID - 1, WorldGenerator.MID + 1 };
        for (int k = 0; k < bx.length; k++) {
            int lx = bx[k], lz = WorldGenerator.MID + (k == 0 ? -2 : 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            bench(g, (lx + 0.5) * c, (lz + 0.5) * c, c);
        }
    }

    /** A small stylized tree: brown trunk (collides) + green leafy canopy. */
    private void tree(Group g, double x, double z, Random rng) {
        double th = 0.7 + rng.nextDouble() * 0.4;        // trunk height
        g.add(new Box(x, th / 2.0, z, 0.12, th / 2.0, 0.12, TRUNK));
        double cr = 0.55 + rng.nextDouble() * 0.35;      // canopy radius
        double cy = th + cr * 0.8;                       // canopy center
        if (cy + cr > WorldGenerator.WALL_H) cy = WorldGenerator.WALL_H - cr; // clamp under ceiling
        int leaf = new Color(50 + rng.nextInt(30), 110 + rng.nextInt(40),
                55 + rng.nextInt(25)).getRGB();
        g.add(new Sphere(x, cy, z, cr, leaf));
    }

    /** A simple park bench: seat + back + legs, low enough to walk near. */
    private void bench(Group g, double x, double z, double c) {
        int wood = new Color(120, 84, 52).getRGB();
        g.add(new Box(x, 0.34, z, c * 0.45, 0.05, 0.28, wood));         // seat
        g.add(new Box(x, 0.6, z - 0.24, c * 0.45, 0.22, 0.05, wood));   // back
        g.add(new Box(x - c * 0.4, 0.17, z, 0.05, 0.17, 0.26, HEDGE));  // legs
        g.add(new Box(x + c * 0.4, 0.17, z, 0.05, 0.17, 0.26, HEDGE));
    }

    // --- Small helpers -----------------------------------------------------

    /** World-space center of an open cell at/after (from local lx,lz), or null if solid. */
    private double[] worldOpenNear(int ccx, int ccz, int lx, int lz, double c) {
        if (lx < 0 || lz < 0 || lx >= WorldGenerator.CHUNK || lz >= WorldGenerator.CHUNK)
            return null;
        if (solidAt(ccx, ccz, lx, lz)) return null;
        int gx = ccx * WorldGenerator.CHUNK + lx;
        int gz = ccz * WorldGenerator.CHUNK + lz;
        return new double[]{ (gx + 0.5) * c, (gz + 0.5) * c };
    }

    private boolean solidAt(int ccx, int ccz, int lx, int lz) {
        if (lx < 0 || lz < 0 || lx >= WorldGenerator.CHUNK || lz >= WorldGenerator.CHUNK)
            return true;
        return gen.isSolid(ccx * WorldGenerator.CHUNK + lx, ccz * WorldGenerator.CHUNK + lz);
    }

    private static long pack(int ccx, int ccz) {
        return ((long) ccx << 32) ^ (ccz & 0xFFFFFFFFL);
    }
}
