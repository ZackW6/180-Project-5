package renderer3d;

/**
 * The vocabulary of {@code environment types} a procedural level can be built
 * from — the "neighborhoods", "sewers", "service tunnels", "plazas" and so on.
 *
 * A {@link Level} is essentially a {@link Biome} {@code ->} weight map plus a
 * palette, so making a NEW kind of place to wander through is a two-step job:
 *
 *   1. add one constant here,
 *   2. teach {@link Decorator} how to furnish it (a new {@code case} in its
 *      {@code decorate} switch) and, if it needs its own wall carving, a new
 *      {@code carve} branch in {@link WorldGenerator}.
 *
 * Nothing in {@link GameWorld} switches on biome ids directly anymore — it asks
 * {@link Level#weightFor} which biomes appear and hands the rest to the generator
 * and decorator. That keeps {@code GameWorld} from growing a new {@code if} for
 * every environment type you invent.
 *
 * <p>The ids are intentionally NOT used as array indices outside this file (they
 * live in a {@code Map} in {@link Level}), so reordering or inserting constants
 * here is safe for already-saved seeds — the seed still hashes to the same
 * biome by NAME via {@link #valueOf}/{@link #name}.
 */
public enum Biome {
    /** Plain twisty perfect maze — the connective tissue of every level. */
    MAZE("Maze"),
    /** Wide open hall with a solid ring and a few stray pillars. */
    PLAZA("Plaza"),
    /** Open hall with a regular lattice of columns. */
    PILLARS("Pillars"),
    /** Sewer: maze punched with a couple of long straight runs. */
    SEWER("Sewer"),
    /** Neighborhood: streets, sidewalks, crooked houses. */
    NEIGHBORHOOD("Neighborhood"),
    /** Park: green clearing with trees, a pond and benches. */
    PARK("Park"),
    /** Service tunnel: mostly one long lit tube with side niches and box pipes. */
    TUNNEL("Service Tunnel"),
    /** Office floor: open carpeted room packed with cubicle walls and desks. */
    OFFICE("Office Floor"),
    /** Library: rows of tall bookshelves forming a stack maze, with a desk or two. */
    LIBRARY("Library"),
    /** Maintenance rail: an open hall with a train track running through it. */
    TRAINS("Service Rail"),
    /** Flooded chamber (level 2): a wide pool with water dripping into it. */
    FLOOD("Flooded Chamber"),
    /** Crystal cavern (level 3): open dark cave full of glowing crystal spires. */
    CRYSTAL("Crystal Cavern"),
    /** Void (level 3): a black emptiness dotted with floating islands & monoliths. */
    VOID("The Void"),
    /** Circuit hall (level 3): neon grid lines and humming light pylons. */
    CIRCUIT("Circuit Hall"),
    /** The crypt (level 3): eerie stone halls with statues, ghost-lit windows and
     *  staircases that climb into the ceiling and go nowhere, plus small fires. */
    CRYPT("The Crypt");

    private final String label;
    Biome(String label) { this.label = label; }

    /** Human-readable name for the HUD. */
    public String label() { return label; }

    @Override
    public String toString() { return label; }
}
