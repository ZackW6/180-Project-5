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
 * Structure of a chunk ({@link #CHUNK} x {@link #CHUNK} cells):
 *  - A perfect maze carved by a seeded recursive backtracker on a room lattice,
 *    then "braided" (a fraction of dead-ends removed) so sight lines are short
 *    and twisty rather than long straight halls.
 *  - A "feature" applied on top: open {@code plaza}, {@code pillars} hall,
 *    {@code sewer} (maze + a few long straight tunnel cuts), {@code neighborhood}
 *    (maze + courtyards + houses), or the plain {@code MAZE}.
 *  - Four point-doors at the midpoints of the four edges are always opened. Unlike
 *    the old full-width central cross, a stub is a single cell that only reaches an
 *    interior room, so it connects neighboring chunks WITHOUT producing an infinite
 *    straight corridor that lines up across every chunk.
 *
 * Lamps are placed deterministically in a minority of chunks (see
 * {@link #lampAnchorFor}) so lighting can stream with the geometry.
 */
public final class WorldGenerator {
    // World scale of one grid cell and the height of a wall.
    public static final double CELL = 2.6;
    public static final double WALL_H = 3.0;
    // Cells per chunk edge (odd so the midpoint door lands on a whole room cell).
    public static final int CHUNK = 11;
    // Index of the edge-midpoint / center line (odd -> sits on a maze room).
    public static final int MID = CHUNK / 2;   // 5

    // Feature kinds a chunk can be.
    public static final int F_MAZE = 0, F_PLAZA = 1, F_PILLARS = 2, F_SEWER = 3,
                            F_NEIGHBORHOOD = 4, F_PARK = 5;
    // Back-compat alias so GameWorld can test for a neighborhood chunk by id.
    public static final int FEATURE_NEIGHBORHOOD = F_NEIGHBORHOOD;

    private final long seed;
    // Cache of built chunk grids (key = chunk coords), so repeated isSolid calls
    // within a chunk do not re-run the maze. Bounded by streaming: old chunks are
    // evicted as they unload (see forgetChunk).
    private final Map<Long, boolean[][]> gridCache = new HashMap<>();

    public WorldGenerator(long seed) {
        this.seed = seed;
    }

    public long getSeed() { return seed; }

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

    /** Feature id for a chunk (public so the world can pick per-feature props). */
    public int featureAt(int ccx, int ccz) { return featureFor(ccx, ccz); }

    public static String featureName(int f) {
        switch (f) {
            case F_PLAZA: return "Plaza";
            case F_PILLARS: return "Pillars";
            case F_SEWER: return "Sewer";
            case F_NEIGHBORHOOD: return "Neighborhood";
            case F_PARK: return "Park";
            default: return "Maze";
        }
    }

    /**
     * Base wall color for a cell: a chunk-coherent stone tone tinted by the
     * feature, with a small deterministic per-cell jitter so flat walls show a
     * subtle mottled texture rather than one uniform hue.
     */
    public int wallColorRGB(int cx, int cz) {
        int ccx = Math.floorDiv(cx, CHUNK);
        int ccz = Math.floorDiv(cz, CHUNK);
        int feature = featureFor(ccx, ccz);
        // Cool-ish stone base, warmed per feature.
        int r = 96, g = 100, b = 120;
        switch (feature) {
            case F_PLAZA:       r = 120; g = 118; b = 108; break; // sandy
            case F_PILLARS:     r = 110; g = 104; b = 96;  break; // warm stone
            case F_SEWER:       r = 70;  g = 90;  b = 80;  break; // damp green-grey
            case F_NEIGHBORHOOD:r = 132; g = 108; b = 90;  break; // brick-ish
            case F_PARK:        r = 90;  g = 120; b = 84;  break; // hedge green (park walls)
            default: break;
        }
        long j = mix((((long) cx) * 0x9E3779B1L) ^ (((long) cz) * 0x85EBCA6BL) ^ seed);
        int d = (int) ((j >>> 40) % 22) - 11;   // -11..10
        r = clamp(r + d); g = clamp(g + d); b = clamp(b + d);
        return (0xFF << 24) | (r << 16) | (g << 8) | b;
    }

    // Ambient colors for the ground and overhead surface.
    public int floorColorRGB()    { return new java.awt.Color(40, 44, 52).getRGB(); }
    public int ceilingColorRGB()  { return new java.awt.Color(30, 32, 40).getRGB(); }

    /**
     * If this chunk carries a streaming lamp, return its world-space {x, z}
     * anchor (the center of an open interior cell near the chunk middle) plus a
     * warm color index; otherwise return null. Deterministic per seed+chunk, and
     * sparse (only ~a third of chunks) so lights stay cheap.
     */
    public double[] lampAnchorFor(int ccx, int ccz) {
        long h = mix(seed ^ (0x27D4EB2F165667B5L * (ccx + 37))
                          ^ (0x165667B19E3779F9L * (ccz + 91)));
        int roll = (int) ((h >>> 34) % 100);
        if (roll >= 34) return null;                       // ~34% of chunks lit
        // Pick one of a few interior odd/odd room cells (always open in every
        // feature), scattered so lamps are not all dead-center.
        int[][] cand = { {MID, MID}, {MID, 3}, {3, MID}, {7, MID}, {MID, 7} };
        int pick = (int) ((h >>> 20) % cand.length);
        int lx = cand[pick][0], lz = cand[pick][1];
        int gx = ccx * CHUNK + lx, gz = ccz * CHUNK + lz;
        if (isSolid(gx, gz)) return null;                  // safety; shouldn't happen
        return new double[]{ (gx + 0.5) * CELL, (gz + 0.5) * CELL };
    }

    /**
     * Deterministic per-chunk RNG, identical to the one used when building the
     * chunk's walls, so props laid down from a fresh instance match the cleared
     * grid exactly. GameWorld uses this for scattered decor (trees, houses, ...).
     */
    public java.util.Random chunkRandom(int ccx, int ccz) {
        return new java.util.Random(mix(seed ^ (0x9E3779B97F4A7C15L * (ccx + 1))
                                        ^ (0xC2B2AE3D27D4EB4FL * (ccz + 1))));
    }

    /**
     * Find an open spawn cell nearest the origin that is not boxed in (the cell
     * and its four neighbors are all open). Deterministic for a given seed.
     * Returns the world-space center {x, z}.
     */
    public double[] findSpawn() {
        // Expand outward in square rings around cell (0,0).
        for (int radius = 0; radius < 64; radius++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    // Only the border of the current ring (skip interior again).
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    if (isSolid(dx, dz)) continue;                       // need an OPEN center
                    if (isSolid(dx + 1, dz) || isSolid(dx - 1, dz)
                            || isSolid(dx, dz + 1) || isSolid(dx, dz - 1)) continue;
                    // Center of the open cell.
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

    /** Deterministic feature id for a chunk. Mazes are the most common. */
    private int featureFor(int ccx, int ccz) {
        long h = mix(seed ^ (0x9E3779B97F4A7C15L * (ccx + 1031))
                          ^ (0xC2B2AE3D27D4EB4FL * (ccz + 1013)));
        int roll = (int) ((h >>> 33) % 100);
        // Weights: maze 42, plaza 12, pillars 10, sewer 12, neighborhood 12, park 12.
        if (roll < 42) return F_MAZE;
        if (roll < 54) return F_PLAZA;
        if (roll < 64) return F_PILLARS;
        if (roll < 76) return F_SEWER;
        if (roll < 88) return F_NEIGHBORHOOD;
        return F_PARK;
    }

    /** Build the solid grid for one chunk (true = wall). */
    private boolean[][] buildChunk(int ccx, int ccz) {
        boolean[][] s = new boolean[CHUNK][CHUNK];
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = true;                 // start fully solid

        Random rng = new Random(mix(seed ^ (0x9E3779B97F4A7C15L * (ccx + 1))
                                      ^ (0xC2B2AE3D27D4EB4FL * (ccz + 1))));
        int feature = featureFor(ccx, ccz);

        switch (feature) {
            case F_PLAZA:    applyPlaza(s, rng); break;
            case F_PILLARS:  applyPillars(s, rng); break;
            case F_SEWER:    applySewer(s, rng); break;
            case F_NEIGHBORHOOD: applyNeighborhood(s, rng, ccx, ccz); break;
            case F_PARK:     applyPark(s, rng); break;
            default:         carveMaze(s, rng); break;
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
     * carving, a fraction of dead-ends is braided away so corridors twist more and
     * you cannot see all the way down a hall.
     */
    private void carveMaze(boolean[][] s, Random rng) {
        int rooms = (CHUNK - 1) / 2;   // 5 for CHUNK=11
        boolean[][] visited = new boolean[rooms][rooms];
        // Iterative DFS with an explicit stack.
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
            // Gather unvisited neighbors.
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
            // Open the wall between (cr,cc) and (nr,nc), and the neighbor room.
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
                // Count open neighbors (rooms joined by a carved wall).
                int open = 0;
                for (int[] d : dirs) {
                    int nr = r + d[0], nc = c + d[1];
                    if (nr < 0 || nc < 0 || nr >= rooms || nc >= rooms) continue;
                    if (!s[ri + d[0]][ci + d[1]]) open++;
                }
                if (open != 1) continue;               // not a dead end
                if (rng.nextInt(100) >= 75) continue;  // braid ~75% of dead-ends
                // Collect walls we could knock down to an in-bounds neighbor.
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
        // Solid outer ring (the four door midpoints are re-opened after).
        for (int i = 0; i < CHUNK; i++) {
            s[i][0] = s[i][CHUNK - 1] = true;
            s[0][i] = s[CHUNK - 1][i] = true;
        }
        // A handful of decorative pillars (single solid cells), kept off the
        // door/center lines so nothing blocks the entrances.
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
     * Deterministic local street lines for a neighborhood chunk: a horizontal
     * street at row {@code [0]} and a vertical street at col {@code [1]}, both in
     * {@code [2, CHUNK-3]}. Pure function of chunk coords so GameWorld can lay road
     * decals on exactly the same lines the walls were cleared on.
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
     * long hall). GameWorld drops houses + sidewalk/road decals + streetlamps.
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
     * Park: one large open green with a solid border ring and a couple of curved
     * paths (kept open) so it is obviously a clearing, not a maze. GameWorld
     * scatters simple trees and a pond across it. Fully open interior + the four
     * edge point-doors guarantees it connects to its neighbors.
     */
    private void applyPark(boolean[][] s, Random rng) {
        for (int i = 0; i < CHUNK; i++)
            for (int j = 0; j < CHUNK; j++)
                s[i][j] = false;                  // clear the whole interior
        // Solid outer ring (doors re-opened by the caller).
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
