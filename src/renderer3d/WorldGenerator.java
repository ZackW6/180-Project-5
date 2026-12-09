package renderer3d;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Deterministic, seed-based infinite-maze generator.
 *
 * The world is an unbounded grid of cells ({@link #CELL} world units on a side).
 * The query that drives everything is {@link #isSolid(int, int)}: given integer
 * cell coordinates it says whether that cell holds a wall. It is a pure function
 * of the cell and the seed, so the same seed ALWAYS produces the same world, and
 * any region can be generated on demand (never precomputed all at once), which is
 * what lets {@link GameWorld} stream chunks in and out cheaply.
 *
 * <p>The generator no longer hard-codes a list of environment types: it is driven
 * by a {@link Level}. Which {@link Biome} a chunk becomes is a weighted draw from
 * {@link Level#select}, so a new themed level (different mix, colors, lamp density,
 * even a brand-new biome) changes only the {@code Level} recipe and the matching
 * carve branch below — never the streaming/lookup machinery here.
 *
 * Structure of a chunk ({@link #CHUNK} x {@link #CHUNK} cells):
 *  - A perfect maze carved by a seeded recursive backtracker on a room lattice,
 *    then "braided" (a fraction of dead-ends removed) so sight lines are short
 *    and twisty rather than long straight halls.
 *  - A biome applied on top (see {@link #buildChunk}): plaza/pillars/park halls,
 *    sewer cuts, a neighborhood with streets, or a service {@link Biome#TUNNEL}.
 *  - Four point-doors at the midpoints of the four edges are always opened so the
 *    whole infinite world stays connected without infinite straight halls.
 *
 * Lamps and level exits are placed deterministically (see {@link #lampAnchorFor}
 * and {@link #exitAnchorFor}) so lighting and the portal stream with the geometry.
 */
public final class WorldGenerator {
    // World scale of one grid cell and the height of a wall.
    public static final double CELL = 2.6;
    public static final double WALL_H = 3.0;
    // Cells per chunk edge (odd so the midpoint door lands on a whole room cell).
    public static final int CHUNK = 11;
    // Index of the edge-midpoint / center line (odd -> sits on a maze room).
    public static final int MID = CHUNK / 2;   // 5

    private final long seed;
    private final Level level;
    // Cache of built chunk grids (key = chunk coords), so repeated isSolid calls
    // within a chunk do not re-run the maze. Bounded by streaming: old chunks are
    // evicted as they unload (see forgetChunk).
    private final Map<Long, boolean[][]> gridCache = new HashMap<>();

    public WorldGenerator(long seed, Level level) {
        this.seed = seed;
        this.level = level;
    }

    public long getSeed() { return seed; }
    public Level getLevel() { return level; }

    // --- Public queries ----------------------------------------------------

    /** True if the world-space cell (cx, cz) is solid wall. Deterministic. */
    public boolean isSolid(int cx, int cz) {
        int ccx = Math.floorDiv(cx, CHUNK);
        int ccz = Math.floorDiv(cz, CHUNK);
        boolean[][] g = grid(ccx, ccz);
        int lx = Math.floorMod(cx, CHUNK);
        int lz = Math.floorMod(cz, CHUNK);
        return g[lx][lz];
    }

    /** Biome for a chunk (public so the world can pick per-biome props). */
    public Biome biomeAt(int ccx, int ccz) { return biomeFor(ccx, ccz); }

    /**
     * Base wall color for a cell: the level's per-biome tint with a small
     * deterministic per-cell jitter so flat walls show a subtle mottled texture
     * rather than one uniform hue.
     */
    public int wallColorRGB(int cx, int cz) {
        int ccx = Math.floorDiv(cx, CHUNK);
        int ccz = Math.floorDiv(cz, CHUNK);
        int rgb = level.wallColorFor(biomeFor(ccx, ccz));
        long j = mix((((long) cx) * 0x9E3779B1L) ^ (((long) cz) * 0x85EBCA6BL) ^ seed);
        int d = (int) ((j >>> 40) % 22) - 11;   // -11..10
        int r = clamp(((rgb >> 16) & 0xFF) + d);
        int g = clamp(((rgb >> 8) & 0xFF) + d);
        int b = clamp((rgb & 0xFF) + d);
        return (0xFF << 24) | (r << 16) | (g << 8) | b;
    }

    // Ambient colors for the ground and overhead surface (from the level palette).
    public int floorColorRGB()   { return level.floorColor(); }
    public int ceilingColorRGB() { return level.ceilingColor(); }

    /**
     * If this chunk carries a streaming lamp, return its world-space {x, z}
     * anchor (the center of an open interior cell near the chunk middle);
     * otherwise null. Density comes from {@link Level#lampChance()}, tunnels
     * string many lights, a town far fewer. Deterministic per seed+chunk.
     */
    public double[] lampAnchorFor(int ccx, int ccz) {
        long h = mix(seed ^ (0x27D4EB2F165667B5L * (ccx + 37))
                          ^ (0x165667B19E3779F9L * (ccz + 91)));
        double roll = ((h >>> 40) & 0xFFFFFF) / (double) 0xFFFFFF;  // 0..1
        if (roll >= level.lampChance()) return null;
        // Pick one of a few interior room cells (always open in every biome),
        // scattered so lamps are not all dead-center.
        int[][] cand = { {MID, MID}, {MID, 3}, {3, MID}, {7, MID}, {MID, 7} };
        int pick = (int) ((h >>> 20) % cand.length);
        int lx = cand[pick][0], lz = cand[pick][1];
        int gx = ccx * CHUNK + lx, gz = ccz * CHUNK + lz;
        if (isSolid(gx, gz)) return null;                  // safety
        return new double[]{ (gx + 0.5) * CELL, (gz + 0.5) * CELL };
    }

    /**
     * If this chunk carries a level-exit portal (only when the level has one, and
     * rolled at {@link Level#exitChance()} like other structures), return its
     * world-space {x, z} center; otherwise null. Deterministic per seed+chunk, so
     * the same portal is always where the player left it.
     */
    public double[] exitAnchorFor(int ccx, int ccz) {
        if (!level.hasNextLevel()) return null;
        long h = mix(seed ^ (0x9E3779B97F4A7C15L * (ccx + 5087))
                          ^ (0xC2B2AE3D27D4EB4FL * (ccz + 4099)));
        double roll = ((h >>> 40) & 0xFFFFFF) / (double) 0xFFFFFF;  // 0..1
        if (roll >= level.exitChance()) return null;
        // Prefer the chunk-center room; fall back to a few open interior cells.
        int[][] cand = { {MID, MID}, {MID, 3}, {3, MID}, {7, MID}, {MID, 7} };
        for (int[] cell : cand) {
            int gx = ccx * CHUNK + cell[0], gz = ccz * CHUNK + cell[1];
            if (!isSolid(gx, gz)) {
                return new double[]{ (gx + 0.5) * CELL, (gz + 0.5) * CELL };
            }
        }
        return null;
    }

    /**
     * Deterministic per-chunk RNG, identical to the one used when building the
     * chunk's walls, so props laid down from a fresh instance match the cleared
     * grid exactly. GameWorld/Decorator use this for scattered decor.
     */
    public Random chunkRandom(int ccx, int ccz) {
        return new Random(mix(seed ^ (0x9E3779B97F4A7C15L * (ccx + 1))
                              ^ (0xC2B2AE3D27D4EB4FL * (ccz + 1))));
    }

    /**
     * Find an open spawn cell nearest the origin that is not boxed in (the cell
     * and its four neighbors are all open). Deterministic for a given seed.
     * Returns the world-space center {x, z}.
     */
    public double[] findSpawn() {
        for (int radius = 0; radius < 64; radius++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    if (isSolid(dx, dz)) continue;                       // need an OPEN center
                    if (isSolid(dx + 1, dz) || isSolid(dx - 1, dz)
                            || isSolid(dx, dz + 1) || isSolid(dx, dz - 1)) continue;
                    double wx = (dx + 0.5) * CELL;
                    double wz = (dz + 0.5) * CELL;
                    return new double[]{ wx, wz };
                }
            }
        }
        return new double[]{ CELL / 2.0, CELL / 2.0 }; // fallback (shouldn't happen)
    }

    /** Drop a cached chunk grid when its chunk unloads, to bound memory. */
    public void forgetChunk(int ccx, int ccz) {
        gridCache.remove(pack(ccx, ccz));
    }

    // --- Internals ---------------------------------------------------------

    private static long pack(int ccx, int ccz) {
        return ((long) ccx << 32) ^ (ccz & 0xFFFFFFFFL);
    }

    private boolean[][] grid(int ccx, int ccz) {
        long key = pack(ccx, ccz);
        boolean[][] g = gridCache.get(key);
        if (g == null) {
            g = buildChunk(ccx, ccz);
            gridCache.put(key, g);
        }
        return g;
    }

    /** Deterministic biome id for a chunk, drawn from the level's weights. */
    private Biome biomeFor(int ccx, int ccz) {
        long h = mix(seed ^ (0x9E3779B97F4A7C15L * (ccx + 1031))
                          ^ (0xC2B2AE3D27D4EB4FL * (ccz + 1013)));
        double u = ((h >>> 33) & 0x7FFFFFF) / (double) 0x7FFFFFF;  // 0..1
        return level.select(u);
    }

    // --- Extra interior floors (office / library / rail) -------------------
    // These wide-open chunk types read better with a distinct floor tone than
    // the level's default, so the decorator can paint its own carpet/wood/ballast.
    public int officeFloorRGB()  { return new java.awt.Color(70, 74, 92).getRGB(); }
    public int libraryFloorRGB() { return new java.awt.Color(92, 74, 56).getRGB(); }
    public int railFloorRGB()    { return new java.awt.Color(52, 52, 58).getRGB(); }
    public int libraryWallRGB()  { return new java.awt.Color(120, 88, 54).getRGB(); }
    public int railBallastRGB()  { return new java.awt.Color(74, 70, 66).getRGB(); }
    public int mossFloorRGB()    { return new java.awt.Color(58, 92, 50).getRGB(); }

    /**
     * Flooded chamber (level 2): an open hall with a shallow waist-high rim so
     * it reads as an overflow basin; the {@link Decorator} floods the floor with
     * water and hangs pipes that drip into it. The mid aisles stay clear so the
     * four point-doors reach the center (guaranteed connectivity).
     */
    private void applyFlood(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        for (int i = 1; i < CHUNK - 1; i++) { s[MID][i] = false; s[i][MID] = false; }
        // A few submerged stub walls for the water to lap against.
        for (int i = 2; i < CHUNK - 2; i += 3)
            for (int j = 2; j < CHUNK - 2; j += 3)
                if (i != MID && j != MID && rng.nextInt(2) == 0)
                    s[i][j] = true;
    }

    /**
     * Crystal cavern (level 3): a maze base punched open into a few large pockets
     * so there are cathedral-like clearings between the walls the {@link Decorator}
     * fills with glowing spires. Stays connected via the standard point-doors.
     */
    private void applyCrystal(boolean[][] s, Random rng, int ccx, int ccz) {
        carveMaze(s, rng);
        int rx = 2 + rng.nextInt(CHUNK - 5);
        int rz = 2 + rng.nextInt(CHUNK - 5);
        for (int i = rx; i < rx + 3 && i < CHUNK - 1; i++)
            for (int j = rz; j < rz + 3 && j < CHUNK - 1; j++)
                s[i][j] = false;                   // open one cathedral pocket
    }

    /**
     * The void (level 3): a nearly empty dark hall (solid ring + sparse lone
     * pillars) so the {@link Decorator} can float islands and monoliths in it.
     * Kept open on the mid lines so it is walkable and connected.
     */
    private void applyVoid(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        for (int i = 1; i < CHUNK - 1; i++) { s[MID][i] = false; s[i][MID] = false; }
        for (int i = 2; i < CHUNK - 2; i += 3)
            for (int j = 2; j < CHUNK - 2; j += 3)
                if (i != MID && j != MID && rng.nextInt(4) == 0)
                    s[i][j] = true;
    }

    /**
     * The crypt (level 3): a mostly-open stone hall (solid border ring) with a
     * scatter of heavy pillars and short interior wall stubs that form alcoves and
     * nooks. The nooks give the {@link Decorator} wall faces to stand statues
     * against, set ghost-lit windows into, and butt dead-end staircases up against.
     * Interior stubs are kept off the mid lines so the point-doors still connect.
     */
    private void applyCrypt(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;                       // open hall
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;          // solid border
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        // Keep the mid cross clear so every point-door reaches the center.
        for (int i = 1; i < CHUNK - 1; i++) { s[MID][i] = false; s[i][MID] = false; }
        // A sparse lattice of pillars for a colonnaded crypt feel.
        for (int i = 2; i < CHUNK - 2; i += 3)
            for (int j = 2; j < CHUNK - 2; j += 3)
                if (i != MID && j != MID && rng.nextInt(2) == 0)
                    s[i][j] = true;
        // A few short interior wall stubs (2 long) creating alcoves/nooks, avoiding
        // the mid lines so they never seal off a door.
        int stubs = 2 + rng.nextInt(3);
        for (int k = 0; k < stubs; k++) {
            int ox = 1 + rng.nextInt(CHUNK - 4);
            int oz = 1 + rng.nextInt(CHUNK - 4);
            boolean horiz = rng.nextBoolean();
            for (int t = 0; t < 2; t++) {
                int gi = horiz ? ox : ox + t;
                int gj = horiz ? oz + t : oz;
                if (gi == MID || gj == MID) continue;  // don't block the mid cross
                if (gi > 0 && gj > 0 && gi < CHUNK - 1 && gj < CHUNK - 1)
                    s[gi][gj] = true;
            }
        }
    }

    /**
     * Circuit hall (level 3): an open grid hall with regularly spaced pylons that
     * the {@link Decorator} dresses in neon floor traces and light columns.
     */
    private void applyCircuit(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        for (int i = 1; i < CHUNK - 1; i++) { s[MID][i] = false; s[i][MID] = false; }
        for (int i = 3; i < CHUNK - 2; i += 4)
            for (int j = 3; j < CHUNK - 2; j += 4)
                if (i != MID && j != MID)
                    s[i][j] = true;                // pylon lattice
    }

    /** Build the solid grid for one chunk (true = wall). */
    private boolean[][] buildChunk(int ccx, int ccz) {
        boolean[][] s = new boolean[CHUNK][CHUNK];
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = true;                 // start fully solid

        Random rng = new Random(mix(seed ^ (0x9E3779B97F4A7C15L * (ccx + 1))
                                      ^ (0xC2B2AE3D27D4EB4FL * (ccz + 1))));
        Biome biome = biomeFor(ccx, ccz);

        switch (biome) {
            case PLAZA:        applyPlaza(s, rng); break;
            case PILLARS:      applyPillars(s, rng); break;
            case SEWER:        applySewer(s, rng); break;
            case NEIGHBORHOOD: applyNeighborhood(s, rng, ccx, ccz); break;
            case PARK:         applyPark(s, rng); break;
            case TUNNEL:       applyTunnel(s, rng, ccx, ccz); break;
            case OFFICE:       applyOffice(s, rng, ccx, ccz); break;
            case LIBRARY:      applyLibrary(s, rng, ccx, ccz); break;
            case TRAINS:       applyTrains(s, rng, ccx, ccz); break;
            case FLOOD:        applyFlood(s, rng, ccx, ccz); break;
            case CRYSTAL:      applyCrystal(s, rng, ccx, ccz); break;
            case VOID:         applyVoid(s, rng, ccx, ccz); break;
            case CIRCUIT:      applyCircuit(s, rng, ccx, ccz); break;
            case CRYPT:        applyCrypt(s, rng, ccx, ccz); break;
            default:           carveMaze(s, rng); break;
        }

        // Point-doors: open ONLY the four edge midpoints. Each touches an interior
        // room, so the whole world stays connected, but there is no continuous
        // straight line through the chunk -> no infinite hallways.
        s[0][MID] = false;
        s[CHUNK - 1][MID] = false;
        s[MID][0] = false;
        s[MID][CHUNK - 1] = false;

        return s;
    }

    /**
     * Recursive-backtracker maze on the odd-cell lattice: cells with odd
     * (i,j) are rooms, even cells are walls; carving removes the wall between two
     * adjacent rooms. Border cells stay solid (doors are added later). After
     * carving, a fraction of dead-ends is braided away so corridors twist more.
     */
    private void carveMaze(boolean[][] s, Random rng) {
        int rooms = (CHUNK - 1) / 2;   // 5 for CHUNK=11
        boolean[][] visited = new boolean[rooms][rooms];
        int[] stackR = new int[rooms * rooms];
        int[] stackC = new int[rooms * rooms];
        int top = 0;
        int sr = rng.nextInt(rooms), sc = rng.nextInt(rooms);
        visited[sr][sc] = true;
        s[2 * sr + 1][2 * sc + 1] = false;      // open starting room
        stackR[top] = sr; stackC[top] = sc; top++;

        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (top > 0) {
            int cr = stackR[top - 1], cc = stackC[top - 1];
            int n = 0;
            int[] nbR = new int[4], nbC = new int[4];
            for (int[] d : dirs) {
                int nr = cr + d[0], nc = cc + d[1];
                if (nr >= 0 && nc >= 0 && nr < rooms && nc < rooms && !visited[nr][nc]) {
                    nbR[n] = nr; nbC[n] = nc; n++;
                }
            }
            if (n == 0) { top--; continue; }      // backtrack
            int pick = rng.nextInt(n);
            int nr = nbR[pick], nc = nbC[pick];
            visited[nr][nc] = true;
            s[cr + nr + 1][cc + nc + 1] = false;
            s[2 * nr + 1][2 * nc + 1] = false;
            stackR[top] = nr; stackC[top] = nc; top++;
        }

        braid(s, rooms, rng);
    }

    /**
     * Remove most dead-ends: for every room that has exactly one open connection,
     * knock out an extra wall to a neighbor, creating loops. This turns long
     * cul-de-sacs into intersecting, twisty passages.
     */
    private void braid(boolean[][] s, int rooms, Random rng) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int r = 0; r < rooms; r++) {
            for (int c = 0; c < rooms; c++) {
                int ri = 2 * r + 1, ci = 2 * c + 1;
                int open = 0;
                for (int[] d : dirs) {
                    int nr = r + d[0], nc = c + d[1];
                    if (nr < 0 || nc < 0 || nr >= rooms || nc >= rooms) continue;
                    if (!s[ri + d[0]][ci + d[1]]) open++;
                }
                if (open != 1) continue;               // not a dead end
                if (rng.nextInt(100) >= 75) continue;  // braid ~75% of dead-ends
                int n = 0;
                int[] kR = new int[4], kC = new int[4];
                for (int[] d : dirs) {
                    int nr = r + d[0], nc = c + d[1];
                    if (nr < 0 || nc < 0 || nr >= rooms || nc >= rooms) continue;
                    if (s[ri + d[0]][ci + d[1]]) { kR[n] = d[0]; kC[n] = d[1]; n++; }
                }
                if (n == 0) continue;
                int pick = rng.nextInt(n);
                s[ri + kR[pick]][ci + kC[pick]] = false;   // open the wall
            }
        }
    }

    /** Large open area with a solid border ring and a few random pillars. */
    private void applyPlaza(boolean[][] s, Random rng) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;                  // clear interior (open floor)
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        int pillars = 3 + rng.nextInt(4);
        for (int p = 0; p < pillars; p++) {
            int i = 2 + rng.nextInt(CHUNK - 4);
            int j = 2 + rng.nextInt(CHUNK - 4);
            if (i == MID || j == MID) continue;
            s[i][j] = true;
        }
    }

    /** Mostly open hall with a regular lattice of pillars. */
    private void applyPillars(boolean[][] s, Random rng) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        for (int i = 3; i < CHUNK - 2; i += 4)
            for (int j = 3; j < CHUNK - 2; j += 4)
                s[i][j] = true;
    }

    /**
     * Sewer: start from a connected maze, then punch a few long straight tunnel
     * cuts so it reads as a sewer, while the tunnel coordinate is randomized per
     * chunk so tunnels do NOT align into infinite corridors across chunks.
     */
    private void applySewer(boolean[][] s, Random rng) {
        carveMaze(s, rng);                        // guarantees connectivity
        int cuts = 2 + rng.nextInt(2);
        for (int t = 0; t < cuts; t++) {
            boolean horizontal = rng.nextBoolean();
            int line = 1 + rng.nextInt(CHUNK - 2); // 1..9
            int a = 1, b = CHUNK - 2;              // keep border ring mostly solid
            for (int i = a; i <= b; i++) {
                if (horizontal) s[i][line] = false;
                else s[line][i] = false;
            }
        }
    }

    /**
     * Deterministic local tube lines for a {@link Biome#TUNNEL} chunk, returned as
     * a flat array of {axis, line} pairs. {@code axis} 0 = a run along X (constant
     * row {@code line}), {@code axis} 1 = a run along Z (constant col {@code line}).
     * A pure function of chunk coords so {@code applyTunnel} and {@link Decorator}
     * put the pipes and lights on exactly the same carved lines.
     */
    public int[] tunnelRuns(int ccx, int ccz) {
        long h = mix(seed ^ (0xBF58476D1CE4E5B9L * (ccx + 613))
                          ^ (0x94D049BB133111EBL * (ccz + 419)));
        // Primary tube: one long run near the middle of the chunk.
        int axis = (int) ((h >>> 33) & 1);
        int line = MID;                                   // reach the two side doors
        // A secondary spur, sometimes a cross, sometimes a short bend.
        int axis2 = (int) (((h >>> 20) & 1) ^ 1);          // usually the other axis
        int line2 = 3 + (int) ((mix(h + 7L) >>> 33) % (CHUNK - 6)); // 3..7
        return new int[]{ axis, line, axis2, line2 };
    }

    /**
     * Service tunnel: a mostly-open chunk carved into one long primary tube (so the
     * corridor reads as a continuous tunnel) plus a secondary spur, a couple of side
     * niches, and a mostly solid outer ring. Unlike the sewer, connectivity to the
     * four doors is guaranteed by running the primary tube straight through MID, and
     * the layout is deliberately open-and-long instead of maze-y.
     */
    private void applyTunnel(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = true;                 // start solid

        int[] runs = tunnelRuns(ccx, ccz);

        // Carve the primary + secondary tube (full interior span -> long halls).
        carveRun(s, runs[0], runs[1]);
        carveRun(s, runs[2], runs[3]);

        // Widen the primary tube to 2 cells so it feels like a tube, not a hall.
        widenRun(s, runs[0], runs[1]);

        // A few side niches off the tubes: short alcoves for props/valves.
        int niches = 2 + rng.nextInt(2);
        for (int n = 0; n < niches; n++) {
            boolean horiz = rng.nextBoolean();
            int line = 1 + rng.nextInt(CHUNK - 2);
            int at = 2 + rng.nextInt(CHUNK - 4);
            if (horiz) { if (line > 0 && line < CHUNK) { s[at][line] = false; if (at+1<CHUNK) s[at+1][line]=false; } }
            else       { if (line > 0 && line < CHUNK) { s[line][at] = false; if (at+1<CHUNK) s[line][at+1]=false; } }
        }

        // Re-solid the outer ring (doors are re-opened by the caller) so tunnels
        // have walls to hang pipes on; the two lines still cross it at the doors.
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        // Keep the tube mouths open where they meet the doors.
        carveRun(s, runs[0], runs[1]);
        carveRun(s, runs[2], runs[3]);
    }

    private static void carveRun(boolean[][] s, int axis, int line) {
        for (int i = 1; i < CHUNK - 1; i++) {
            if (axis == 0) s[i][line] = false;   // along X, constant row=line
            else           s[line][i] = false;   // along Z, constant col=line
        }
    }

    private static void widenRun(boolean[][] s, int axis, int line) {
        int l2 = line + 1;
        if (l2 >= CHUNK - 1) l2 = line - 1;
        if (l2 < 1) return;
        for (int i = 1; i < CHUNK - 1; i++) {
            if (axis == 0) s[i][l2] = false;
            else           s[l2][i] = false;
        }
    }

    /**
     * Office floor: an open carpeted room (solid ring + four point-doors keep it
     * connected) that the {@link Decorator} fills with cubicle walls and desks.
     * A few structural columns break up the openness so it still reads as a maze.
     */
    private void applyOffice(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;                  // open floor plan
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        for (int i = 3; i < CHUNK - 2; i += 4)
            for (int j = 3; j < CHUNK - 2; j += 4)
                if (i != MID && j != MID && rng.nextInt(3) != 0)
                    s[i][j] = true;
    }

    /**
     * Library: an open hall whose {@link Decorator} fills with long bookshelf
     * "stack" rows that form the maze. The two mid aisles stay clear so the four
     * point-doors always reach the center; shelves only stand on open cells.
     */
    private void applyLibrary(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        for (int i = 1; i < CHUNK - 1; i++) { s[MID][i] = false; s[i][MID] = false; }
    }

    /**
     * Service rail: a mostly-open maintenance hall with a solid ring. The MID
     * row/column stay clear as the main rail corridor so a train track laid by
     * the {@link Decorator} continues straight through neighbor chunks.
     */
    private void applyTrains(boolean[][] s, Random rng, int ccx, int ccz) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        for (int i = 1; i < CHUNK - 1; i++) { s[MID][i] = false; s[i][MID] = false; }
        for (int i = 2; i < CHUNK - 2; i += 3)
            for (int j = 2; j < CHUNK - 2; j += 3)
                if (i != MID && j != MID && rng.nextInt(3) == 0)
                    s[i][j] = true;
    }

    /**
     * Deterministic pipe-drip anchors for a chunk whose biome leaks water
     * ({@link Biome#TUNNEL}/{@link Biome#SEWER}). The {@link Decorator} draws the
     * dripping pipe; {@link GameWorld} streams a small animated falling-drop Box
     * at each anchor. Returns a flat array of {x, z, topY, phase01} quads
     * (possibly empty). Deterministic per seed+chunk.
     */
    public double[] dripAnchorsFor(int ccx, int ccz) {
        Biome b = biomeFor(ccx, ccz);
        double chance = (b == Biome.TUNNEL) ? 0.9
                      : (b == Biome.FLOOD)  ? 1.0     // flooded rooms always leak
                      : (b == Biome.SEWER)  ? 0.5
                      : (b == Biome.CRYSTAL)? 0.4 : 0.0;
        if (chance <= 0.0) return new double[0];
        long h0 = mix(seed ^ (0x8F3F73DFL * (ccx + 131)) ^ (0x3B9ACA57L * (ccz + 271)));
        double roll = ((h0 >>> 40) & 0xFFFFFF) / (double) 0xFFFFFF;
        if (roll >= chance) return new double[0];
        Random r = new Random(mix(h0));
        int count = 1 + r.nextInt((b == Biome.TUNNEL || b == Biome.FLOOD) ? 4 : 2);
        double[] out = new double[count * 4];
        int n = 0;
        int[] runs = (b == Biome.TUNNEL) ? tunnelRuns(ccx, ccz) : null;
        int tries = 0;
        while (n < count && tries++ < 24) {
            int ox, oz;
            if (runs != null && r.nextBoolean()) {
                int axis = runs[0]; int line = runs[1];
                int i = 1 + r.nextInt(CHUNK - 2);
                ox = (axis == 0) ? i : line; oz = (axis == 0) ? line : i;
            } else {
                ox = 1 + r.nextInt(CHUNK - 2); oz = 1 + r.nextInt(CHUNK - 2);
            }
            int gx = ccx * CHUNK + ox, gz = ccz * CHUNK + oz;
            if (isSolid(gx, gz)) continue;               // must be walkable/open
            out[n * 4 + 0] = (gx + 0.5) * CELL;
            out[n * 4 + 1] = (gz + 0.5) * CELL;
            out[n * 4 + 2] = WALL_H - 0.35;              // drip origin height
            out[n * 4 + 3] = r.nextDouble();             // animation phase offset
            n++;
        }
        if (n < count) {
            double[] trimmed = new double[n * 4];
            System.arraycopy(out, 0, trimmed, 0, n * 4);
            return trimmed;
        }
        return out;
    }

    /**
     * Rare "very bright light in a small room" anchor for a service-tunnel biome
     * chunk ({@link Biome#TUNNEL}/{@link Biome#SEWER}/{@link Biome#FLOOD}), or
     * {@code null}. The {@link Decorator} builds the little glowing nook here and
     * {@link GameWorld} streams a strong light at the same point, so the two stay
     * aligned without the marker itself having to emit. Deterministic per seed+chunk
     * and intentionally uncommon so it reads as a surprise.
     */
    public double[] brightAnchorsFor(int ccx, int ccz) {
        Biome b = biomeFor(ccx, ccz);
        double chance = (b == Biome.FLOOD) ? 0.14
                      : (b == Biome.SEWER) ? 0.10
                      : (b == Biome.TUNNEL)? 0.06 : 0.0;
        if (chance <= 0.0) return null;
        long h = mix(seed ^ (0x51A7F3E9C0B15D24L * (ccx + 7349))
                          ^ (0x2E1B3A6F7D4C9B01L * (ccz + 5501)));
        double roll = ((h >>> 40) & 0xFFFFFF) / (double) 0xFFFFFF;
        if (roll >= chance) return null;
        // Sit it off-center in an open interior cell so the nook doesn't block a door.
        int[][] cand = { {MID, 3}, {3, MID}, {MID, 7}, {7, MID}, {MID, MID} };
        int pick = (int) ((h >>> 20) % cand.length);
        int lx = cand[pick][0], lz = cand[pick][1];
        int gx = ccx * CHUNK + lx, gz = ccz * CHUNK + lz;
        if (isSolid(gx, gz)) return null;
        return new double[]{ (gx + 0.5) * CELL, (gz + 0.5) * CELL };
    }

    /**
     * Deterministic ANIMATED FIRE anchors for a chunk. Each is a small burning pile
     * that the {@link Decorator} builds (logs + a flickering flame) and the
     * {@link GameWorld} streams as a warm flickering light at the same spot. Returns
     * a flat array of {x, z, scale, phase01} quads (possibly empty). Fires are most
     * common in the eerie {@link Biome#CRYPT} (burning offerings/debris) and rare
     * elsewhere, so they read as unsettling pockets of moving light. Deterministic
     * per seed+chunk so the same fire is always where the player left it.
     */
    public double[] fireAnchorsFor(int ccx, int ccz) {
        Biome b = biomeFor(ccx, ccz);
        double chance = (b == Biome.CRYPT)  ? 0.85
                      : (b == Biome.SEWER)  ? 0.12
                      : (b == Biome.TUNNEL) ? 0.08
                      : (b == Biome.VOID)   ? 0.10 : 0.0;
        if (chance <= 0.0) return new double[0];
        long h0 = mix(seed ^ (0x2F6B4C9AL * (ccx + 613)) ^ (0x7A9E2D13L * (ccz + 827)));
        double roll = ((h0 >>> 40) & 0xFFFFFF) / (double) 0xFFFFFF;
        if (roll >= chance) return new double[0];
        Random r = new Random(mix(h0));
        int count = 1 + r.nextInt((b == Biome.CRYPT) ? 3 : 1);
        double[] out = new double[count * 4];
        int n = 0;
        int tries = 0;
        while (n < count && tries++ < 24) {
            int ox = 1 + r.nextInt(CHUNK - 2), oz = 1 + r.nextInt(CHUNK - 2);
            if (ox == MID || oz == MID) continue;       // keep the mid doors clear
            int gx = ccx * CHUNK + ox, gz = ccz * CHUNK + oz;
            if (isSolid(gx, gz)) continue;              // fires sit on open floor
            out[n * 4 + 0] = (gx + 0.5) * CELL;         // world x
            out[n * 4 + 1] = (gz + 0.5) * CELL;         // world z
            out[n * 4 + 2] = 0.8 + r.nextDouble() * 0.6; // size scale (~0.8..1.4)
            out[n * 4 + 3] = r.nextDouble();            // animation phase offset
            n++;
        }
        if (n < count) {
            double[] trimmed = new double[n * 4];
            System.arraycopy(out, 0, trimmed, 0, n * 4);
            return trimmed;
        }
        return out;
    }

    /**
     * Deterministic local street lines for a neighborhood chunk: a horizontal
     * street at row {@code [0]} and a vertical street at col {@code [1]}, both in
     * {@code [2, CHUNK-3]}. Pure function of chunk coords so the decorator can lay
     * road decals on exactly the same lines the walls were cleared on.
     */
    public int[] neighborhoodStreets(int ccx, int ccz) {
        long h = mix(seed ^ (0xBF58476D1CE4E5B9L * (ccx + 977))
                          ^ (0x94D049BB133111EBL * (ccz + 877)));
        int r = 2 + (int) ((h >>> 33) % (CHUNK - 4));        // 2..CHUNK-3
        int c = 2 + (int) ((mix(h + 0x1234L) >>> 33) % (CHUNK - 4));
        return new int[]{ r, c };
    }

    /**
     * Neighborhood: a maze base (guarantees connectivity) with a horizontal and a
     * vertical "street" opened across the interior, so it reads as a town block
     * with cross roads. Streets are randomized per chunk (rarely aligning into one
     * long hall). The decorator drops houses + sidewalk/road decals + streetlamps.
     */
    private void applyNeighborhood(boolean[][] s, Random rng, int ccx, int ccz) {
        carveMaze(s, rng);
        int[] st = neighborhoodStreets(ccx, ccz);
        int streetR = st[0], streetC = st[1];
        for (int i = 1; i < CHUNK - 1; i++) {
            s[i][streetC] = false;                  // vertical street
            s[streetR][i] = false;                  // horizontal street
        }
        // Widen the crossing into a small square so the center reads as an
        // intersection rather than a 1-cell hall.
        for (int i = streetR - 1; i <= streetR + 1; i++)
            for (int j = streetC - 1; j <= streetC + 1; j++)
                if (i > 0 && j > 0 && i < CHUNK - 1 && j < CHUNK - 1)
                    s[i][j] = false;
    }

    /**
     * Park: one large open green with a solid border ring. Fully open interior +
     * the four edge point-doors guarantees it connects to its neighbors. The
     * decorator scatters trees, a pond and benches across it.
     */
    private void applyPark(boolean[][] s, Random rng) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;                  // clear the whole interior
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
    }

    // --- Hashing helpers ---------------------------------------------------

    /** SplitMix64 finalizer: good avalanche for cheap deterministic hashing. */
    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
}
