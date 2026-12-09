package renderer3d;

import java.awt.Color;
import java.util.EnumMap;
import java.util.Map;

/**
 * A fully data-driven level recipe. A level is NOT a hand-authored map — it is a
 * set of numbers that tells {@link WorldGenerator} and {@link Decorator} how to
 * procedurally build one:
 *
 *  <ul>
 *    <li>{@link #weights} — which {@link Biome}s appear and how often (the
 *        "distribution"). Only biomes listed here ever generate, so changing the
 *        mix (or adding a brand-new biome) is just a few map puts.</li>
 *    <li>palette — floor/ceiling/ambient tints and a per-biome wall color with a
 *        fallback, so a new biome needs no generator change to get a color.</li>
 *    <li>lamps — density, height, color, range, intensity (tunnels get many,
 *        bright, low lights; neighborhoods fewer, warmer ones).</li>
 *    <li>exit — the per-chunk chance of spawning the glowing {@code next level}
 *        portal, mirroring how other structures are rolled.</li>
 *    <li>{@link #weirdness} — 0..1 how far props are sunk/tilted from "correct",
 *        because off-kilter houses and leaning pipes look better than tidy ones.</li>
 *  </ul>
 *
 * Two recipes ship: {@link #neighborhood()} (level 1) and {@link #serviceTunnels()}
 * (level 2). Adding a third themed level is a new static factory plus one line in
 * {@link TestWorld} — no core logic touched.
 */
public final class Level {
    private final String name;
    private final String blurb;

    // --- Distribution: biome -> relative weight (only listed biomes generate). ---
    private final Map<Biome, Integer> weights = new EnumMap<>(Biome.class);

    // --- Palette. ---
    private int floorColor   = new Color(40, 44, 52).getRGB();
    private int ceilingColor = new Color(30, 32, 40).getRGB();
    private double ambient   = 0.60;
    // Per-biome wall tint; anything absent falls back to defaultWall.
    private final Map<Biome, Integer> wallTint = new EnumMap<>(Biome.class);
    private int defaultWall  = new Color(96, 100, 120).getRGB();

    // --- Streaming lamps. ---
    private double lampChance = 0.34;              // fraction of chunks that are lit
    private double lampRange  = 15.0;
    private double lampIntensity = 1.2;
    private int    lampColor  = new Color(255, 214, 150).getRGB();
    private double lampHeightBelowCeiling = 0.6;   // lamp y = WALL_H - this

    // --- Level exit portal (0 => this level has no exit / is the final one). ---
    private double exitChance = 0.0;
    private int    exitColor  = new Color(120, 255, 180).getRGB();

    // --- Procedural look. ---
    private double weirdness = 0.5;                // 0 = tidy, 1 = very askew

    private Level(String name, String blurb) {
        this.name = name;
        this.blurb = blurb;
    }

    // --- Read-only accessors used by generator / world / decorator. ---

    public String name()  { return name; }
    public String blurb() { return blurb; }

    public int defaultWallColor()      { return defaultWall; }
    public int wallColorFor(Biome b)   { return wallTint.getOrDefault(b, defaultWall); }

    public int floorColor()   { return floorColor; }
    public int ceilingColor() { return ceilingColor; }
    public double ambient()   { return ambient; }

    public double lampChance()   { return lampChance; }
    public double lampRange()    { return lampRange; }
    public double lampIntensity(){ return lampIntensity; }
    public int    lampColor()    { return lampColor; }
    public double lampHeight()   { return WorldGenerator.WALL_H - lampHeightBelowCeiling; }

    public double exitChance() { return exitChance; }
    public int    exitColor()  { return exitColor; }
    public boolean hasNextLevel() { return exitChance > 0.0; }

    public double weirdness() { return weirdness; }

    /**
     * Pick a biome for a unit random value in {@code [0,1)} using the cumulative
     * weight table. EnumMap iteration is ordinal-stable, so the mapping from a
     * given {@code u} to a biome is reproducible across runs.
     */
    public Biome select(double u) {
        int total = 0;
        for (int w : weights.values()) total += w;
        if (total <= 0) return Biome.MAZE;
        double target = u * total;
        double acc = 0;
        for (Map.Entry<Biome, Integer> e : weights.entrySet()) {
            acc += e.getValue();
            if (target < acc) return e.getKey();
        }
        return weights.keySet().iterator().next(); // floating-point safety net
    }

    // --- Fluent builder used only by the factories below. ---

    private Level weight(Biome b, int w) { weights.put(b, w); return this; }
    private Level tint(Biome b, int rgb)  { wallTint.put(b, rgb); return this; }

    // =========================================================================
    //  Level 1 — the overgrown, half-flooded town. Lots of surface variety.
    // =========================================================================
    public static Level neighborhood() {
        Level L = new Level(
                "Level 1 — Old Town",
                "A flooded town gone maze-like: crooked houses, parks, plazas and sewers.");

        L.floorColor   = new Color(46, 48, 42).getRGB();
        L.ceilingColor = new Color(26, 28, 36).getRGB();
        L.ambient      = 0.62;
        L.defaultWall  = new Color(104, 100, 116).getRGB();

        // Distribution over the town.
        L.weight(Biome.MAZE, 26)
         .weight(Biome.NEIGHBORHOOD, 22)
         .weight(Biome.PARK, 12)
         .weight(Biome.PLAZA, 10)
         .weight(Biome.PILLARS, 7)
         .weight(Biome.SEWER, 8)
         .weight(Biome.OFFICE, 9)
         .weight(Biome.LIBRARY, 6);

        // A warmer, lived-in palette.
        L.tint(Biome.MAZE,        new Color(104, 100, 116).getRGB());
        L.tint(Biome.PLAZA,       new Color(120, 118, 108).getRGB());
        L.tint(Biome.PILLARS,     new Color(110, 104, 96).getRGB());
        L.tint(Biome.SEWER,       new Color(70, 90, 80).getRGB());
        L.tint(Biome.NEIGHBORHOOD,new Color(132, 108, 90).getRGB());
        L.tint(Biome.PARK,        new Color(90, 120, 84).getRGB());
        L.tint(Biome.TUNNEL,      new Color(86, 92, 96).getRGB());
        L.tint(Biome.OFFICE,      new Color(96, 104, 128).getRGB());
        L.tint(Biome.LIBRARY,     new Color(120, 92, 60).getRGB());
        L.tint(Biome.TRAINS,      new Color(88, 90, 96).getRGB());

        // Warm streetlamps in ~a third of chunks.
        L.lampChance   = 0.34;
        L.lampColor    = new Color(255, 214, 150).getRGB();
        L.lampRange    = 15.0;
        L.lampIntensity= 1.2;

        // A chance to find the glowing exit to Level 2.
        L.exitChance   = 0.06;
        L.exitColor    = new Color(120, 255, 180).getRGB();

        L.weirdness    = 0.65;   // houses lean and settle unevenly
        return L;
    }

    // =========================================================================
    //  Level 2 — the service tunnels beneath the town: long lit tubes, box pipes.
    // =========================================================================
    public static Level serviceTunnels() {
        Level L = new Level(
                "Level 2 — Service Tunnels",
                "Cold maintenance tunnels: long tubes, box pipes, conduit and a string of lights.");

        L.floorColor   = new Color(34, 36, 44).getRGB();
        L.ceilingColor = new Color(22, 24, 30).getRGB();
        L.ambient      = 0.50;                 // gloomier; let the lights do the work
        L.defaultWall  = new Color(86, 92, 96).getRGB();

        // Distribution: tunnels dominate, sewers + maze for variety, few open areas,
        // plus a flooded chamber type where water drips into overflow pools.
        L.weight(Biome.TUNNEL,  46)
         .weight(Biome.MAZE,    14)
         .weight(Biome.SEWER,   14)
         .weight(Biome.TRAINS,  11)
         .weight(Biome.FLOOD,   9)
         .weight(Biome.PILLARS, 3)
         .weight(Biome.PLAZA,   3);

        // Cold industrial wall tints.
        L.tint(Biome.TUNNEL,      new Color(92, 98, 104).getRGB());
        L.tint(Biome.SEWER,       new Color(66, 88, 78).getRGB());
        L.tint(Biome.MAZE,        new Color(80, 84, 96).getRGB());
        L.tint(Biome.PILLARS,     new Color(96, 92, 88).getRGB());
        L.tint(Biome.PLAZA,       new Color(100, 98, 92).getRGB());
        L.tint(Biome.NEIGHBORHOOD,new Color(110, 96, 84).getRGB());
        L.tint(Biome.PARK,        new Color(70, 96, 72).getRGB());
        L.tint(Biome.TRAINS,      new Color(88, 90, 96).getRGB());
        L.tint(Biome.OFFICE,      new Color(90, 96, 116).getRGB());
        L.tint(Biome.LIBRARY,     new Color(110, 84, 56).getRGB());
        L.tint(Biome.FLOOD,       new Color(70, 92, 96).getRGB());

        // Many cool, low lights strung along the corridors.
        L.lampChance    = 0.85;
        L.lampColor     = new Color(170, 210, 235).getRGB();
        L.lampRange     = 13.0;
        L.lampIntensity = 1.5;
        L.lampHeightBelowCeiling = 0.45;

        // A rare glowing portal down to Level 3, the crystal realm.
        L.exitChance   = 0.05;
        L.exitColor    = new Color(180, 150, 255).getRGB();

        L.weirdness = 0.4;   // pipes sag and buckle a little, but stay plumb-ish
        return L;
    }

    // =========================================================================
    //  Level 3 — the Hollow: a lightless, oppressive descent. No crystals, no
    //  neon, no purple. Near-black cold palette, a barely-there ambient so you
    //  can only see a few metres ahead, and rare sickly lamps that leave most of
    //  the maze in darkness. The dripping SEWER/TUNNEL biomes supply the
    //  sound-and-shadow dread. This is the final level (no exit).
    // =========================================================================
    public static Level theHollow() {
        Level L = new Level(
                "Level 3 — The Hollow",
                "A cold, forgotten crypt beneath everything. Stone statues watch, "
              + "dead staircases climb into the ceiling, and small fires gutter in "
              + "the dark. Something is down here with you.");

        // Only a few percent darker than Level 2 (ambient 0.50): you can still see
        // the geometry, but the palette is drained to cold, dead bone/grey so the
        // whole place reads as a lightless mausoleum rather than a neon cavern.
        L.floorColor   = new Color(40, 42, 46).getRGB();
        L.ceilingColor = new Color(24, 26, 32).getRGB();
        L.ambient      = 0.46;
        L.defaultWall  = new Color(78, 82, 84).getRGB();

        // Distribution: the eerie crypt dominates (statues / windows / dead stairs),
        // with claustrophobic maze, dripping sewer and dark void for variety. No
        // CRYSTAL, no CIRCUIT — those neon eras are gone.
        L.weight(Biome.CRYPT,   40)
         .weight(Biome.MAZE,    24)
         .weight(Biome.VOID,    18)
         .weight(Biome.SEWER,   10)
         .weight(Biome.TUNNEL,   8);

        // Cold, desaturated stone tints. The crypt is a little lighter (bone) so the
        // statues read; the void stays the darkest for a sense of open emptiness.
        L.tint(Biome.CRYPT,   new Color(96, 98, 96).getRGB());
        L.tint(Biome.MAZE,    new Color(74, 78, 82).getRGB());
        L.tint(Biome.VOID,    new Color(40, 42, 50).getRGB());
        L.tint(Biome.SEWER,   new Color(62, 78, 72).getRGB());
        L.tint(Biome.TUNNEL,  new Color(72, 78, 86).getRGB());

        // Sparse, cold, faint lamps. Darkness carries most of the dread, and where
        // there IS light it is pale and short-ranged so shapes loom out late. The
        // flickering fires (see WorldGenerator/Decorator) add warm, moving pools.
        L.lampChance    = 0.28;
        L.lampColor     = new Color(150, 170, 190).getRGB();
        L.lampRange     = 12.0;
        L.lampIntensity = 1.25;
        L.lampHeightBelowCeiling = 0.55;

        // Final level: no further exit.
        L.exitChance = 0.0;

        // Subtly off-kilter — statues lean, stairs are a touch askew — the wrongness
        // you feel more than see.
        L.weirdness = 0.5;
        return L;
    }
}
