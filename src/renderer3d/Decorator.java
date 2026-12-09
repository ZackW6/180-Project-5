package renderer3d;

import java.awt.Color;
import java.util.Random;

/**
 * Procedural prop placer: given one loaded chunk's local grid it furnishes that
 * chunk with everything readable about its {@link Biome} — crooked houses, park
 * trees and ponds, plaza fountains, and service-tunnel box pipes, valves and wall
 * lights.
 *
 * Two design goals:
 *
 *  <ol>
 *    <li><b>Everything is procedural and deterministic.</b> Layouts are driven by
 *        {@link WorldGenerator#chunkRandom} (same seed as the walls), so the same
 *        seed always re-places the same props and they never float over a solid
 *        cell — each prop is dropped only on cells {@code gen.isSolid} reports open.</li>
 *    <li><b>It is allowed to look wrong — on purpose.</b> {@link #weird} sinks a
 *        finished sub-assembly into the ground and tilts it by a small random
 *        amount scaled by {@link Level#weirdness()}, so houses lean, roofs sit
 *        lopsided and pipes buckle. Because a prop is built as a child
 *        {@link Group}, one rotation/offset moves the whole assembly together, and
 *        collision still works: {@link Box} measures against its world center and
 *        inverse-rotates, so a leaning house collides as a leaning house.</li>
 *  </ol>
 *
 * Adding props for a new biome is a single new {@code case} here — {@link GameWorld}
 * never lists biomes itself.
 */
public final class Decorator {
    private final WorldGenerator gen;
    private final Level level;
    private final double c;
    private final double wallH;

    // Shared industrial / natural palette.
    private static final int CONCRETE = new Color(150, 150, 158).getRGB();
    private static final int ASPHALT  = new Color(46, 46, 52).getRGB();
    private static final int ROADLINE = new Color(206, 186, 92).getRGB();
    private static final int WALK     = new Color(152, 152, 158).getRGB();
    private static final int TRUNK    = new Color(92, 64, 44).getRGB();
    private static final int WATER    = new Color(50, 96, 150).getRGB();
    private static final int PIPE     = new Color(96, 104, 112).getRGB();
    private static final int PIPE_DK  = new Color(62, 68, 74).getRGB();
    private static final int RUST     = new Color(120, 74, 48).getRGB();
    private static final int METAL    = new Color(70, 74, 82).getRGB();
    // New real-life palettes for the extra biomes.
    private static final int CARPET   = new Color(70, 74, 92).getRGB();
    private static final int CUBICLE  = new Color(150, 152, 140).getRGB();
    private static final int DESK     = new Color(120, 96, 70).getRGB();
    private static final int SCREEN   = new Color(20, 22, 26).getRGB();
    private static final int CHAIR    = new Color(40, 44, 52).getRGB();
    private static final int SHELF    = new Color(90, 62, 40).getRGB();
    private static final int RAIL     = new Color(150, 150, 158).getRGB();
    private static final int TIE      = new Color(70, 54, 40).getRGB();

    public Decorator(WorldGenerator gen, Level level) {
        this.gen = gen;
        this.level = level;
        this.c = WorldGenerator.CELL;
        this.wallH = WorldGenerator.WALL_H;
    }

    /** Furnish chunk (ccx,ccz) into the chunk's local group {@code g}. */
    public void decorate(Group g, int ccx, int ccz) {
        Random rng = gen.chunkRandom(ccx, ccz);
        switch (gen.biomeAt(ccx, ccz)) {
            case NEIGHBORHOOD: neighborhood(g, ccx, ccz, rng); break;
            case PARK:         park(g, ccx, ccz, rng); break;
            case PLAZA:
            case PILLARS:      plazaMarker(g, ccx, ccz, rng); break;
            case TUNNEL:       tunnel(g, ccx, ccz, rng); break;
            case SEWER:        sewer(g, ccx, ccz, rng); break;
            case OFFICE:       office(g, ccx, ccz, rng); break;
            case LIBRARY:      library(g, ccx, ccz, rng); break;
            case TRAINS:       trains(g, ccx, ccz, rng); break;
            case FLOOD:        flood(g, ccx, ccz, rng); break;
            case CRYSTAL:      crystal(g, ccx, ccz, rng); break;
            case VOID:         voidRealm(g, ccx, ccz, rng); break;
            case CIRCUIT:      circuit(g, ccx, ccz, rng); break;
            case CRYPT:        crypt(g, ccx, ccz, rng); break;
            default: break;                         // plain maze: walls only
        }
    }

    // --- Weirdness ---------------------------------------------------------

    /**
     * Apply the deliberate off-kilter look to a finished sub-assembly: a random
     * yaw, a small pitch/roll scaled by {@link Level#weirdness()}, and a partial
     * sink into the floor. The whole group moves as one, so prop parts stay glued
     * together even while leaning.
     */
    private void weird(Group sub, Random rng) {
        double wk = level.weirdness();
        if (wk <= 0.0) return;
        double yaw = (rng.nextDouble() - 0.5) * Math.PI * 2 * (0.25 + 0.5 * wk); // occasional big turn
        double tilt = (rng.nextDouble() - 0.5) * 0.28 * wk;                        // pitch/roll radians
        double sink = rng.nextDouble() * 0.5 * wk;                                  // bury a little
        sub.setRotation(tilt, yaw, tilt * 0.6);
        // Drop the group's base a touch below the floor plane (children follow).
        sub.setPosition(sub.getX(), -sink, sub.getZ());
    }

    /**
     * Stronger variant of {@link #weird} for furniture that should read as badly
     * placed: a full random yaw, large pitch AND roll (tumble on every axis), and a
     * deep sink into the floor. Used for the abandoned sofas.
     */
    private void weirdAllAxes(Group sub, Random rng) {
        double wk = Math.max(0.7, level.weirdness());
        double yaw = (rng.nextDouble() - 0.5) * Math.PI * 2;
        double pitch = (rng.nextDouble() - 0.5) * 1.0 * wk;
        double roll = (rng.nextDouble() - 0.5) * 1.0 * wk;
        double sink = (0.3 + rng.nextDouble() * 0.5) * wk;
        sub.setRotation(pitch, yaw, roll);
        sub.setPosition(sub.getX(), -sink, sub.getZ());
    }

    // --- Neighborhood ------------------------------------------------------

    /** Asphalt streets on the cleared lines, sidewalks, and crooked houses. */
    private void neighborhood(Group g, int ccx, int ccz, Random rng) {
        int[] st = gen.neighborhoodStreets(ccx, ccz);
        int streetZ = st[0], streetX = st[1];

        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            if (!solidAt(ccx, ccz, i, streetZ)) roadDecal(g, i, streetZ, true);
            if (!solidAt(ccx, ccz, streetX, i)) roadDecal(g, streetX, i, false);
        }
        // Dashed center lines.
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i += 2) {
            if (!solidAt(ccx, ccz, i, streetZ)) dash(g, i, streetZ, true);
            if (!solidAt(ccx, ccz, streetX, i)) dash(g, streetX, i, false);
        }
        // Sidewalk slabs flanking the horizontal street.
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            if (!solidAt(ccx, ccz, i, streetZ - 1)) walkDecal(g, i, streetZ - 1);
            if (!solidAt(ccx, ccz, i, streetZ + 1)) walkDecal(g, i, streetZ + 1);
        }

        // Houses: a few small footprints near the crossing, each placed weirdly.
        int placed = 0;
        int[][] spots = {
            {streetX + 1, streetZ + 1}, {streetX - 1, streetZ - 1},
            {streetX + 1, streetZ - 1}, {streetX - 1, streetZ + 1},
            {2, 2}, {WorldGenerator.CHUNK - 4, 2}, {2, WorldGenerator.CHUNK - 4}
        };
        for (int[] sp : spots) {
            if (placed >= 4) break;
            int lx = sp[0], lz = sp[1];
            if (lx < 1 || lz < 1 || lx > WorldGenerator.CHUNK - 3 || lz > WorldGenerator.CHUNK - 3)
                continue;
            // 2x2 open footprint, not on a street line.
            if (solidAt(ccx, ccz, lx, lz) || solidAt(ccx, ccz, lx + 1, lz)
                    || solidAt(ccx, ccz, lx, lz + 1) || solidAt(ccx, ccz, lx + 1, lz + 1))
                continue;
            if (overlapsStreet(lx, lz, streetX, streetZ)) continue;
            double bx = (lx + 1.0) * c, bz = (lz + 1.0) * c;   // local center of 2x2
            Group house = house(bx, 0, bz, rng);
            weird(house, rng);
            g.add(house);
            placed++;
        }

        // Abandoned furniture spilled onto the open blocks: tall dinner sets and
        // sofas tumbled on every axis and half-sunk into the ground.
        int furniture = 2 + rng.nextInt(3);
        int fplaced = 0, ftries = 0;
        while (fplaced < furniture && ftries++ < 60) {
            int lx = 2 + rng.nextInt(WorldGenerator.CHUNK - 4);
            int lz = 2 + rng.nextInt(WorldGenerator.CHUNK - 4);
            if (solidAt(ccx, ccz, lx, lz) || solidAt(ccx, ccz, lx + 1, lz)
                    || solidAt(ccx, ccz, lx, lz + 1) || solidAt(ccx, ccz, lx + 1, lz + 1))
                continue;
            if (overlapsStreet(lx, lz, streetX, streetZ)) continue;
            double x = (lx + 1.0) * c, z = (lz + 1.0) * c;
            Group f;
            if (rng.nextBoolean()) {
                f = diningSet(x, z, rng);
                weird(f, rng);                       // a little off, but mostly upright
            } else {
                f = sofa(x, z, rng);
                weirdAllAxes(f, rng);                // tumbled on every axis + sunk
            }
            g.add(f);
            fplaced++;
        }
    }

    /** A little house sub-assembly (origin at its footprint center, base at y=0). */
    private Group house(double bx, double by, double bz, Random rng) {
        Group h = new Group(bx, by, bz);
        int[] wallOpts = { new Color(150, 112, 90).getRGB(),
                           new Color(176, 150, 120).getRGB(),
                           new Color(132, 120, 128).getRGB(),
                           new Color(188, 168, 132).getRGB() };
        int[] roofOpts = { new Color(96, 58, 48).getRGB(),
                           new Color(70, 60, 90).getRGB(),
                           new Color(60, 70, 64).getRGB() };
        int wall = wallOpts[rng.nextInt(wallOpts.length)];
        int roof = roofOpts[rng.nextInt(roofOpts.length)];

        double hw = c * (0.62 + rng.nextDouble() * 0.2);   // vary footprint a touch
        double hd = c * (0.62 + rng.nextDouble() * 0.2);
        double wh = 1.3 + rng.nextDouble() * 0.4;          // keep top under the ceiling
        double rh = 0.7 + rng.nextDouble() * 0.5;
        h.add(new Box(0, wh / 2.0, 0, hw, wh / 2.0, hd, wall));
        h.add(new Pyramid(0, wh + rh / 2.0, 0, Math.max(hw, hd) + 0.12, rh, roof));
        double front = hd + 0.02;
        h.add(new Box(0, 0.5, front, 0.30, 0.5, 0.04, new Color(70, 46, 30).getRGB()));
        h.add(new Box(-hw * 0.55, wh * 0.62, front, 0.24, 0.24, 0.03,
                new Color(150, 210, 240).getRGB()));
        // Windows cut VERY low to the ground, looking into other (dark) rooms.
        int glassLow = new Color(120, 150, 170).getRGB();
        int roomDark = new Color(24, 26, 34).getRGB();
        h.add(new Box(hw * 0.35, 0.26, front, 0.26, 0.20, 0.05, roomDark));
        h.add(new Box(hw * 0.35, 0.26, front + 0.01, 0.24, 0.18, 0.02, glassLow));
        h.add(new Box(-hw - 0.02, 0.24, hd * 0.2, 0.05, 0.18, 0.26, roomDark));
        h.add(new Box(-hw - 0.01, 0.24, hd * 0.2, 0.02, 0.16, 0.24, glassLow));
        // A framed painting with a very simple drawing hung near the door.
        if (rng.nextInt(2) == 0) h.add(painting(-hw * 0.15, 0.95, front, rng));
        // A warm lit window now and then so houses read as occupied.
        if (rng.nextBoolean()) {
            h.add(new LightSource(0, wh + 0.2, front, 0.10,
                    new Color(255, 210, 150).getRGB()).setRange(6.0).setIntensity(0.8));
        }
        return h;
    }

    /**
     * A framed picture with a childlike drawing (stick figure) built from thin
     * dark boxes on a pale canvas. Returns a Group whose local origin is the
     * painting's center, mounted flush to a wall facing +Z.
     */
    private Group painting(double px, double py, double pz, Random rng) {
        Group p = new Group(px, py, pz);
        double pw = 0.30, ph = 0.38;
        int frame = new Color(70, 50, 26).getRGB();
        int canvas = new Color(232, 226, 202).getRGB();
        int ink = new Color(40, 40, 48).getRGB();
        p.add(new Box(0, 0, 0, pw, ph, 0.02, frame));
        p.add(new Box(0, 0, 0.02, pw - 0.06, ph - 0.06, 0.01, canvas));
        // Stick figure: head + body + two arms + two legs, drawn with thin boxes.
        p.add(new Box(-0.05, 0.10, 0.03, 0.035, 0.035, 0.005, ink));      // head
        p.add(new Box(-0.05, 0.0, 0.03, 0.012, 0.09, 0.005, ink));        // body
        p.add(new Box(-0.05, 0.03, 0.03, 0.07, 0.012, 0.005, ink));       // arms
        p.add(new Box(-0.085, -0.10, 0.03, 0.012, 0.07, 0.005, ink));     // leg L
        p.add(new Box(-0.015, -0.10, 0.03, 0.012, 0.07, 0.005, ink));     // leg R
        // A little sun in the corner.
        p.add(new Box(0.11, 0.14, 0.03, 0.03, 0.03, 0.005,
                new Color(230, 180, 60).getRGB()));
        return p;
    }

    /**
     * An awkwardly tall dinner set: a raised table and four chairs with absurdly
     * long legs, so the furniture reads as just slightly wrong. Built around a
     * local origin at its footprint center (base y = 0).
     */
    private Group diningSet(double x, double z, Random rng) {
        Group d = new Group(x, 0, z);
        int wood = new Color(120, 90, 58).getRGB();
        int chair = new Color(70, 60, 66).getRGB();
        double th = 1.05 + rng.nextDouble() * 0.25;      // table top height (tall)
        double tw = c * 0.55, td = c * 0.34;
        d.add(new Box(0, th, 0, tw, 0.05, td, wood));    // top
        double[] lx = {-tw * 0.85, tw * 0.85}, lz = {-td * 0.8, td * 0.8};
        for (double ax : lx) for (double az : lz)
            d.add(new Box(ax, th / 2, az, 0.05, th / 2, 0.05, wood));
        // Four chairs, each with comically tall legs and a high back.
        double[][] cp = {{-tw - 0.28, 0}, {tw + 0.28, 0}, {0, -td - 0.28}, {0, td + 0.28}};
        for (double[] pos : cp) {
            double seatH = 0.72 + rng.nextDouble() * 0.18;
            Group ch = new Group(pos[0], 0, pos[1]);
            ch.add(new Box(0, seatH, 0, 0.20, 0.04, 0.20, chair));
            ch.add(new Box(0, seatH + 0.32, -0.18, 0.20, 0.32, 0.03, chair));
            double[] cxx = {-0.16, 0.16}, czz = {-0.16, 0.16};
            for (double ax : cxx) for (double az : czz)
                ch.add(new Box(ax, seatH / 2, az, 0.03, seatH / 2, 0.03, chair));
            weird(ch, rng);
            d.add(ch);
        }
        return d;
    }

    /** An abandoned sofa (seat + back + arms) meant to be tumbled and sunk. */
    private Group sofa(double x, double z, Random rng) {
        Group s = new Group(x, 0, z);
        int[] fabric = { new Color(96, 66, 70).getRGB(), new Color(70, 82, 96).getRGB(),
                         new Color(80, 92, 72).getRGB() };
        int cloth = fabric[rng.nextInt(fabric.length)];
        double sl = c * 0.7, sw = 0.30;
        s.add(new Box(0, 0.28, 0, sl, 0.20, sw, cloth));          // seat
        s.add(new Box(0, 0.62, -sw + 0.06, sl, 0.34, 0.10, cloth)); // back
        s.add(new Box(-sl + 0.06, 0.42, 0, 0.10, 0.16, sw, cloth)); // arm L
        s.add(new Box(sl - 0.06, 0.42, 0, 0.10, 0.16, sw, cloth));  // arm R
        return s;
    }

    // --- Park --------------------------------------------------------------

    private void park(Group g, int ccx, int ccz, Random rng) {
        int trees = 6 + rng.nextInt(6);
        int planted = 0, tries = 0;
        while (planted < trees && tries++ < 60) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            if (lx == WorldGenerator.MID || lz == WorldGenerator.MID) continue;
            Group t = tree((lx + 0.5) * c, (lz + 0.5) * c, rng);
            weird(t, rng);
            g.add(t);
            planted++;
        }
        // Pond in a clear corner block.
        int px = 2, pz = 2;
        if (!solidAt(ccx, ccz, px, pz) && !solidAt(ccx, ccz, px + 1, pz)
                && !solidAt(ccx, ccz, px, pz + 1) && !solidAt(ccx, ccz, px + 1, pz + 1)) {
            double x = (px + 1.0) * c, z = (pz + 1.0) * c;
            g.add(new Plane(x, 0.02, z, c * 1.8, c * 1.4, 3, WATER));
            g.add(new Box(x, 0.06, z - c * 0.75, c * 1.0, 0.06, 0.14, CONCRETE));
            g.add(new Box(x, 0.06, z + c * 0.75, c * 1.0, 0.06, 0.14, CONCRETE));
        }
        // Two benches near the center cross.
        int[] bxs = { WorldGenerator.MID - 1, WorldGenerator.MID + 1 };
        for (int k = 0; k < bxs.length; k++) {
            int lx = bxs[k], lz = WorldGenerator.MID + (k == 0 ? -2 : 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            bench(g, (lx + 0.5) * c, (lz + 0.5) * c, rng);
        }
    }

    private Group tree(double x, double z, Random rng) {
        Group t = new Group(x, 0, z);
        double th = 0.7 + rng.nextDouble() * 0.4;
        t.add(new Box(0, th / 2.0, 0, 0.12, th / 2.0, 0.12, TRUNK));
        double cr = 0.55 + rng.nextDouble() * 0.35;
        double cy = th + cr * 0.8;
        if (cy + cr > wallH) cy = wallH - cr;
        int leaf = new Color(50 + rng.nextInt(30), 110 + rng.nextInt(40),
                55 + rng.nextInt(25)).getRGB();
        t.add(new Sphere(0, cy, 0, cr, leaf));
        return t;
    }

    private void bench(Group g, double x, double z, Random rng) {
        Group b = new Group(x, 0, z);
        int wood = new Color(120, 84, 52).getRGB();
        b.add(new Box(0, 0.34, 0, c * 0.45, 0.05, 0.28, wood));
        b.add(new Box(0, 0.6, -0.24, c * 0.45, 0.22, 0.05, wood));
        b.add(new Box(-c * 0.4, 0.17, 0, 0.05, 0.17, 0.26, METAL));
        b.add(new Box(c * 0.4, 0.17, 0, 0.05, 0.17, 0.26, METAL));
        weird(b, rng);
        g.add(b);
    }

    // --- Plaza / pillars ---------------------------------------------------

    private void plazaMarker(Group g, int ccx, int ccz, Random rng) {
        int[][] cand = { {WorldGenerator.MID, WorldGenerator.MID} };
        for (int[] cell : cand) {
            if (solidAt(ccx, ccz, cell[0], cell[1])) continue;
            double x = (cell[0] + 0.5) * c, z = (cell[1] + 0.5) * c;
            int stone = new Color(120, 118, 110).getRGB();
            g.add(new Box(x, 0.22, z, c * 0.5, 0.22, c * 0.5, stone));
            g.add(new Box(x, 0.5, z, c * 0.28, 0.28, c * 0.28, WATER));
            g.add(new LightSource(x, 0.9, z, 0.12, new Color(180, 220, 255).getRGB())
                    .setRange(0).setIntensity(0));
            // A few scattered crates so plazas feel used, some tipped over.
            int crates = rng.nextInt(3);
            for (int k = 0; k < crates; k++) {
                int lx = 2 + rng.nextInt(WorldGenerator.CHUNK - 4);
                int lz = 2 + rng.nextInt(WorldGenerator.CHUNK - 4);
                if (solidAt(ccx, ccz, lx, lz)) continue;
                double s = c * 0.22;
                Group crate = new Group((lx + 0.5) * c, s, (lz + 0.5) * c);
                crate.add(new Box(0, 0, 0, s, s, s, RUST));
                weird(crate, rng);
                g.add(crate);
            }
            return;
        }
    }

    // --- Sewer (below the town, on level 1) --------------------------------

    /** A sewer chunk: a couple of rusty pipes and a puddle, plus the maze. */
    private void sewer(Group g, int ccx, int ccz, Random rng) {
        int pipes = 2 + rng.nextInt(2);
        for (int p = 0; p < pipes; p++) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            boolean horiz = rng.nextBoolean();
            pipe(g, (lx + 0.5) * c, (lz + 0.5) * c, horiz, rng, 0.18);
        }
        moss(g, ccx, ccz, rng, 3);
        dripDecor(g, ccx, ccz);   // occasional leaking pipe + wet ring
        brightRoom(g, ccx, ccz);
    }

    // --- Service tunnel (level 2 signature biome) --------------------------

    /**
     * Line the carved tubes with box pipes (floor runs + overhead runs), hang
     * regular wall lights, drop valves and a few puddles, and bolt on junction
     * boxes. The layout follows {@link WorldGenerator#tunnelRuns} exactly so pipes
     * sit on open floor and against the walls they hug.
     */
    private void tunnel(Group g, int ccx, int ccz, Random rng) {
        int[] runs = gen.tunnelRuns(ccx, ccz);
        int axis = runs[0], line = runs[1];
        int axis2 = runs[2], line2 = runs[3];

        // Primary tube: box pipes hugging BOTH walls so the corridor is lined.
        for (int side = 0; side < 2; side++) {
            int wo = (side == 0) ? 1 : -1;
            for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
                int ox = (axis == 0) ? i : line + wo;
                int oz = (axis == 0) ? line + wo : i;
                if (solidAt(ccx, ccz, ox, oz)) continue;
                floorPipe(g, (ox + 0.5) * c, (oz + 0.5) * c, axis == 0, rng);
            }
        }
        // Overhead service pipes running the whole length of the primary tube.
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            int ox = (axis == 0) ? i : line;
            int oz = (axis == 0) ? line : i;
            if (solidAt(ccx, ccz, ox, oz)) continue;
            double cxw = (ox + 0.5) * c, czw = (oz + 0.5) * c;
            g.add(new Box(cxw, wallH - 0.35, czw,
                    (axis == 0) ? c * 0.5 : 0.14, 0.14, (axis == 0) ? 0.14 : c * 0.5, PIPE));
        }
        // Secondary spur gets a floor pipe run too, so pipes branch like a network.
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            int ox = (axis2 == 0) ? i : line2;
            int oz = (axis2 == 0) ? line2 : i;
            if (solidAt(ccx, ccz, ox, oz)) continue;
            if (rng.nextInt(2) == 0) continue;
            floorPipe(g, (ox + 0.5) * c, (oz + 0.5) * c, axis2 == 0, rng);
        }

        // Wall-mounted lights strung along the primary tube, fairly dense.
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i += 2) {
            int ox = (axis == 0) ? i : line;
            int oz = (axis == 0) ? line : i;
            if (solidAt(ccx, ccz, ox, oz)) continue;
            double cxw = (ox + 0.5) * c, czw = (oz + 0.5) * c;
            double ly = wallH - 0.7;
            g.add(new Box(cxw, ly, czw, 0.16, 0.06, 0.16, METAL));
            g.add(new LightSource(cxw, ly - 0.18, czw, 0.10, level.lampColor())
                    .setRange(0).setIntensity(0));   // marker; real light is streamed
        }

        // Valves & a buckle where the two tubes meet.
        int jx = (axis == 0) ? line : runs[3];
        int jz = (axis == 0) ? runs[3] : line;
        if (!solidAt(ccx, ccz, jx, jz)) {
            Group valve = new Group((jx + 0.5) * c, 0.7, (jz + 0.5) * c);
            valve.add(new Box(0, 0, 0, 0.16, 0.7, 0.16, PIPE_DK));
            valve.add(new Box(0, 0.7, 0, 0.26, 0.06, 0.26, RUST));
            weird(valve, rng);
            g.add(valve);
        }

        // A few puddles (dark, flat) and loose pipes off the main line.
        int extras = 2 + rng.nextInt(3);
        for (int p = 0; p < extras; p++) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            if (rng.nextBoolean()) {
                g.add(new Plane((lx + 0.5) * c, 0.02, (lz + 0.5) * c,
                        c * 0.7, c * 0.5, 2, new Color(30, 40, 46).getRGB()));
            } else {
                pipe(g, (lx + 0.5) * c, (lz + 0.5) * c, rng.nextBoolean(), rng, 0.16);
            }
        }

        dripDecor(g, ccx, ccz);   // visual source of the animated leaks
        moss(g, ccx, ccz, rng, 4);
        brightRoom(g, ccx, ccz);
    }

    /** A low box pipe lying along the floor of a tube (hugging the wall side). */
    private void floorPipe(Group g, double x, double z, boolean horiz, Random rng) {
        double h = 0.16 + rng.nextDouble() * 0.06;
        double sink = -rng.nextDouble() * 0.06 * level.weirdness();   // sag slightly
        g.add(new Box(x, h + sink, z,
                horiz ? c * 0.5 : h, h, horiz ? h : c * 0.5, PIPE));
        // Support bracket on the wall.
        g.add(new Box(x, 0.08, z, 0.05, 0.08, 0.05, PIPE_DK));
    }

    /** A standalone pipe segment (used in sewers and loose tunnel pipes). */
    private void pipe(Group g, double x, double z, boolean horiz, Random rng, double h) {
        Group p = new Group(x, h, z);
        p.add(new Box(0, 0, 0, horiz ? c * 0.45 : h, h, horiz ? h : c * 0.45, PIPE));
        p.add(new Box(horiz ? c * 0.2 : 0, h * 0.9, horiz ? 0 : c * 0.2,
                0.05, 0.05, 0.05, RUST));
        weird(p, rng);
        g.add(p);
    }

    // --- Office floor (level 1) --------------------------------------------

    /**
     * An office floor: carpet, then a grid of cubicles (waist-high partition
     * walls) each with a desk, a dark monitor and an office chair. Some desks
     * are knocked askew via {@link #weird} so the floor looks abandoned.
     */
    private void office(Group g, int ccx, int ccz, Random rng) {
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++)
            for (int j = 1; j < WorldGenerator.CHUNK - 1; j++)
                if (!solidAt(ccx, ccz, i, j))
                    g.add(new Plane((i + 0.5) * c, 0.02, (j + 0.5) * c,
                            c, c, 1, CARPET));
        // Cubicles on a 2x2 footprint, skipping door aisles (MID) and columns.
        for (int i = 1; i < WorldGenerator.CHUNK - 3; i += 2) {
            for (int j = 1; j < WorldGenerator.CHUNK - 3; j += 2) {
                if (i == WorldGenerator.MID || j == WorldGenerator.MID) continue;
                if (solidAt(ccx, ccz, i, j) || solidAt(ccx, ccz, i + 1, j)
                        || solidAt(ccx, ccz, i, j + 1) || solidAt(ccx, ccz, i + 1, j + 1))
                    continue;
                if (rng.nextInt(4) == 0) continue;   // gaps between clusters
                cubicle(g, (i + 1.0) * c, (j + 1.0) * c, rng);
            }
        }
    }

    /** One cubicle: three partition walls, a desk, a monitor, a chair. */
    private void cubicle(Group g, double x, double z, Random rng) {
        Group k = new Group(x, 0, z);
        double half = c * 0.5;
        int part = CUBICLE;
        double ph = 1.15;                    // waist-high partition
        k.add(new Box(-half, ph / 2.0, 0, 0.05, ph / 2.0, half, part));   // left wall
        k.add(new Box(0, ph / 2.0, -half, half, ph / 2.0, 0.05, part));   // back wall
        // Desk against the back wall.
        k.add(new Box(0, 0.74, -half + 0.30, half * 0.7, 0.04, 0.30, DESK));
        k.add(new Box(-half * 0.55, 0.37, -half + 0.30, 0.05, 0.37, 0.28, METAL));
        k.add(new Box(half * 0.55, 0.37, -half + 0.30, 0.05, 0.37, 0.28, METAL));
        // Monitor.
        k.add(new Box(0, 1.02, -half + 0.34, 0.26, 0.16, 0.03, SCREEN));
        k.add(new Box(0, 0.82, -half + 0.34, 0.05, 0.05, 0.05, METAL));
        // Office chair (seat + back + post), often shoved off-center.
        double chx = (rng.nextDouble() - 0.5) * half * 0.6;
        double chz = (rng.nextDouble() - 0.2) * half * 0.6;
        k.add(new Box(chx, 0.48, chz, 0.22, 0.05, 0.22, CHAIR));
        k.add(new Box(chx, 0.78, chz - 0.20, 0.20, 0.24, 0.04, CHAIR));
        k.add(new Box(chx, 0.24, chz, 0.04, 0.24, 0.04, METAL));
        weird(k, rng);
        g.add(k);
    }

    // --- Library (level 1) -------------------------------------------------

    /**
     * A library: wooden floor, then long double-sided bookshelf "stacks" whose
     * end gaps form the maze aisles. A reading table or two and a warm lamp.
     */
    private void library(Group g, int ccx, int ccz, Random rng) {
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++)
            for (int j = 1; j < WorldGenerator.CHUNK - 1; j++)
                if (!solidAt(ccx, ccz, i, j))
                    g.add(new Plane((i + 0.5) * c, 0.02, (j + 0.5) * c,
                            c, c, 1, gen.libraryFloorRGB()));
        // Horizontal shelf rows every 2 cells, broken at the MID aisle.
        for (int row = 2; row < WorldGenerator.CHUNK - 2; row += 2) {
            if (row == WorldGenerator.MID) continue;
            for (int col = 1; col < WorldGenerator.CHUNK - 1; col++) {
                if (col == WorldGenerator.MID) continue;
                if (solidAt(ccx, ccz, col, row)) continue;
                if (rng.nextInt(5) == 0) continue;   // occasional gap = cross-aisle
                bookshelf(g, (col + 0.5) * c, (row + 0.5) * c, true, rng);
            }
        }
        // A reading table near a corner.
        int tx = 2, tz = WorldGenerator.CHUNK - 3;
        if (!solidAt(ccx, ccz, tx, tz) && !solidAt(ccx, ccz, tx + 1, tz)) {
            double x = (tx + 1.0) * c, z = (tz + 0.5) * c;
            Group t = new Group(x, 0, z);
            t.add(new Box(0, 0.74, 0, c * 0.7, 0.05, c * 0.4, DESK));
            t.add(new Box(-c * 0.6, 0.37, 0, 0.05, 0.37, c * 0.35, METAL));
            t.add(new Box(c * 0.6, 0.37, 0, 0.05, 0.37, c * 0.35, METAL));
            // An open book.
            t.add(new Box(0, 0.80, 0, 0.18, 0.02, 0.14, new Color(230, 224, 200).getRGB()));
            weird(t, rng);
            g.add(t);
            g.add(new LightSource(x, 1.5, z, 0.12, new Color(255, 220, 160).getRGB())
                    .setRange(6.0).setIntensity(0.7));
        }
    }

    /** A tall double-sided bookshelf unit with colored book spines. */
    private void bookshelf(Group g, double x, double z, boolean horiz, Random rng) {
        Group b = new Group(x, 0, z);
        double hh = 1.9;                       // tall stack
        double len = c * 0.5;
        if (horiz) b.add(new Box(0, hh / 2.0, 0, len, hh / 2.0, 0.16, SHELF));
        else       b.add(new Box(0, hh / 2.0, 0, 0.16, hh / 2.0, len, SHELF));
        // A few rows of book spines (colored thin boxes) on the shelf faces.
        for (int shelf = 0; shelf < 3; shelf++) {
            double sy = 0.4 + shelf * 0.55;
            for (int s = 0; s < 4; s++) {
                double off = -len + 0.18 + s * (len * 0.5);
                int book = new Color(70 + rng.nextInt(150),
                        40 + rng.nextInt(120), 40 + rng.nextInt(120)).getRGB();
                if (horiz) b.add(new Box(off, sy, 0.17, 0.09, 0.20, 0.03, book));
                else       b.add(new Box(0.17, sy, off, 0.03, 0.20, 0.09, book));
            }
        }
        weird(b, rng);
        g.add(b);
    }

    // --- Service rail (level 2) -------------------------------------------

    /**
     * A maintenance rail hall: ballast floor, a straight train track running
     * along the MID corridor (rails + ties), and a couple of crates/oil drums.
     * Because the MID row/column are kept clear by the generator, the track
     * reads as a continuous rail line across neighboring chunks.
     */
    private void trains(Group g, int ccx, int ccz, Random rng) {
        boolean alongX = rng.nextBoolean();
        int line = WorldGenerator.MID;
        int ballast = gen.railBallastRGB();
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            int ox = alongX ? i : line;
            int oz = alongX ? line : i;
            if (solidAt(ccx, ccz, ox, oz)) continue;
            g.add(new Plane((ox + 0.5) * c, 0.03, (oz + 0.5) * c,
                    c, c * 0.9, 1, ballast));
            // Ties (sleepers) across the track.
            double tx = (ox + 0.5) * c, tz = (oz + 0.5) * c;
            g.add(new Box(tx, 0.06, tz,
                    alongX ? c * 0.32 : 0.10, 0.05, alongX ? 0.10 : c * 0.32, TIE));
            // Two rails running the length, offset to either side of center.
            double ro = c * 0.24;
            double rx = alongX ? tx : tx - ro, rz = alongX ? tz - ro : tz;
            g.add(new Box(rx, 0.14, rz,
                    alongX ? c * 0.5 : 0.05, 0.05, alongX ? 0.05 : c * 0.5, RAIL));
            double rx2 = alongX ? tx : tx + ro, rz2 = alongX ? tz + ro : tz;
            g.add(new Box(rx2, 0.14, rz2,
                    alongX ? c * 0.5 : 0.05, 0.05, alongX ? 0.05 : c * 0.5, RAIL));
        }
        // A dolly/crate beside the track, tipped over sometimes.
        for (int p = 0; p < 2; p++) {
            int lx = 2 + rng.nextInt(WorldGenerator.CHUNK - 4);
            int lz = 2 + rng.nextInt(WorldGenerator.CHUNK - 4);
            if (solidAt(ccx, ccz, lx, lz) || lz == line || lx == line) continue;
            double s = c * 0.28;
            Group crate = new Group((lx + 0.5) * c, s, (lz + 0.5) * c);
            crate.add(new Box(0, 0, 0, s, s, s, RUST));
            weird(crate, rng);
            g.add(crate);
        }
    }

    // --- Animated water drips (shared by sewer + tunnel) ------------------

    /**
     * Paint the static part of a leak: a short hanging pipe stub and a wet floor
     * ring at every {@link WorldGenerator#dripAnchorsFor} position. The falling
     * drop itself is an animated top-level Box owned by {@link GameWorld}.
     */
    private void dripDecor(Group g, int ccx, int ccz) {
        boolean flooded = (gen.biomeAt(ccx, ccz) == Biome.FLOOD);
        double[] anchors = gen.dripAnchorsFor(ccx, ccz);
        for (int i = 0; i + 3 < anchors.length; i += 4) {
            double wx = anchors[i], wz = anchors[i + 1], ty = anchors[i + 2];
            // Convert world -> chunk-local.
            double span = WorldGenerator.CHUNK * c;
            double lx = wx - ccx * span, lz = wz - ccz * span;
            // Hanging pipe stub above the drip.
            g.add(new Box(lx, ty + 0.22, lz, 0.09, 0.22, 0.09, PIPE_DK));
            g.add(new Box(lx, ty + 0.02, lz, 0.12, 0.05, 0.12, RUST));
            // Wet ring / ripple where the drop lands (a touch higher over flood water).
            g.add(new Plane(lx, flooded ? 0.17 : 0.025, lz, c * (flooded ? 0.7 : 0.5),
                    c * (flooded ? 0.7 : 0.5), 2, new Color(40, 70, 110).getRGB()));
        }
    }

    /**
     * Scattered moss: small dark-green floor patches on open cells, so damp
     * tunnels/sewers/floods read as overgrown. Deterministic per chunk.
     */
    private void moss(Group g, int ccx, int ccz, Random rng, int patches) {
        int moss = gen.mossFloorRGB();
        int placed = 0, tries = 0;
        while (placed < patches && tries++ < 60) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
            double s = c * (0.55 + rng.nextDouble() * 0.4);
            g.add(new Plane(x, 0.03, z, s, s * (0.6 + rng.nextDouble() * 0.5),
                    2, moss));
            // A couple of little moss tufts (thin boxes) for a fuzzy edge.
            if (rng.nextInt(2) == 0) {
                g.add(new Box(x, 0.06, z, 0.10, 0.06, 0.10,
                        new Color(70, 110, 58).getRGB()));
            }
            placed++;
        }
    }

    /**
     * The rare very-bright small room: a warm glowing floor tile, a bright lamp
     * column with an open cube head, and a marker at the streamed
     * {@link WorldGenerator#brightAnchorsFor} point. The nook's strong illumination
     * itself is a streamed light owned by {@link GameWorld} (scene lights are
     * cosmetic markers only), drawn here so the geometry lines up exactly.
     */
    private void brightRoom(Group g, int ccx, int ccz) {
        double[] a = gen.brightAnchorsFor(ccx, ccz);
        if (a == null) return;
        double span = WorldGenerator.CHUNK * c;
        double lx = a[0] - ccx * span, lz = a[1] - ccz * span;
        int warm = new Color(255, 246, 220).getRGB();
        int panel = new Color(255, 250, 235).getRGB();
        // Bright floor tile + four thin corner posts framing the nook.
        g.add(new Plane(lx, 0.04, lz, c * 0.92, c * 0.92, 1, warm));
        double off = c * 0.42, ph = wallH;
        g.add(new Box(lx - off, ph / 2, lz - off, 0.08, ph / 2, 0.08, METAL));
        g.add(new Box(lx + off, ph / 2, lz - off, 0.08, ph / 2, 0.08, METAL));
        g.add(new Box(lx - off, ph / 2, lz + off, 0.08, ph / 2, 0.08, METAL));
        g.add(new Box(lx + off, ph / 2, lz + off, 0.08, ph / 2, 0.08, METAL));
        // Glowing head: a bright cube near the ceiling with the marker light.
        g.add(new Box(lx, wallH - 0.55, lz, 0.34, 0.16, 0.34, panel));
        g.add(new Box(lx, wallH - 0.9, lz, 0.12, 0.2, 0.12, METAL));
        g.add(new LightSource(lx, wallH - 0.7, lz, 0.5, panel)
                .setRange(0).setIntensity(0));   // marker; real light is streamed
    }

    // --- Flooded chamber (level 2) ----------------------------------------

    /**
     * A basin half-filled with still water: a dark translucent surface over every
     * open cell, submerged stub walls poking through, moss, and — from
     * {@link #dripDecor} — hanging pipes dripping onto the water (the drops
     * themselves are streamed by {@link GameWorld}).
     */
    private void flood(Group g, int ccx, int ccz, Random rng) {
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++)
            for (int j = 1; j < WorldGenerator.CHUNK - 1; j++)
                if (!solidAt(ccx, ccz, i, j))
                    g.add(new Plane((i + 0.5) * c, 0.14, (j + 0.5) * c,
                            c, c, 1, new Color(34, 74, 96).getRGB()));
        moss(g, ccx, ccz, rng, 5);
        dripDecor(g, ccx, ccz);   // pipes dripping onto the water surface
        brightRoom(g, ccx, ccz);
    }

    // --- Crystal cavern (level 3) -----------------------------------------

    /**
     * A cavern of glowing spires: tall tapered crystals in assorted jewel hues
     * dropped on open cells, plus floor-drip water and light pooling under the
     * taller ones (marker only; illumination is streamed).
     */
    private void crystal(Group g, int ccx, int ccz, Random rng) {
        int[] hues = {
            new Color(150, 90, 220).getRGB(), new Color(90, 150, 240).getRGB(),
            new Color(210, 110, 190).getRGB(), new Color(120, 220, 210).getRGB(),
            new Color(190, 160, 250).getRGB()
        };
        int count = 6 + rng.nextInt(6);
        int placed = 0, tries = 0;
        while (placed < count && tries++ < 80) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            if (lx == WorldGenerator.MID || lz == WorldGenerator.MID) continue;
            double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
            int hue = hues[rng.nextInt(hues.length)];
            double th = 0.8 + rng.nextDouble() * (wallH - 0.9);   // some floor to ceiling
            double base = 0.16 + rng.nextDouble() * 0.22;
            Group cr = new Group(x, 0, z);
            cr.add(new Box(0, th * 0.32, 0, base * 0.7, th * 0.32, base * 0.7, hue));
            cr.add(new Pyramid(0, th * 0.6, 0, base, th * 0.55, hue));
            // A small cluster of baby crystals at the foot.
            for (int k = 0; k < 2; k++) {
                double ox = (rng.nextDouble() - 0.5) * base * 3, oz = (rng.nextDouble() - 0.5) * base * 3;
                double sh = 0.2 + rng.nextDouble() * 0.35;
                cr.add(new Pyramid(ox, sh / 2, oz, base * 0.4, sh, hue));
            }
            weird(cr, rng);
            g.add(cr);
            placed++;
        }
        dripDecor(g, ccx, ccz);   // occasional cavern drip
    }

    // --- The void (level 3) ------------------------------------------------

    /**
     * A dark emptiness with floating stone islands and lone monoliths. Islands sit
     * well above the head (non-colliding visuals are still Boxes, but placed high so
     * they never block the walkable floor); monoliths are tall slabs on open cells.
     */
    private void voidRealm(Group g, int ccx, int ccz, Random rng) {
        int stone = new Color(40, 38, 62).getRGB();
        int stoneDk = new Color(28, 26, 44).getRGB();
        // Floating islands: small slabs kept high so their lowest point stays above
        // the player's collision ring (y ~ 1.6). They are still solid Boxes, so
        // dipping into head space would create invisible air-walls — hence the
        // high floor, shallow underside, and no sink/rotation here.
        int isles = 3 + rng.nextInt(4);
        int placed = 0, tries = 0;
        while (placed < isles && tries++ < 60) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
            double s = c * (0.22 + rng.nextDouble() * 0.18);        // small slab (<= ~1.04)
            double fy = wallH - 0.35 - s * 0.28;                    // top just under ceiling
            Group isl = new Group(x, fy, z);
            isl.add(new Box(0, 0, 0, s, s * 0.28, s, stone));
            isl.add(new Pyramid(0, -s * 0.28, 0, s * 0.85, s * 0.3, stoneDk)); // short underside
            // Faint glow so the island reads in the dark.
            isl.add(new Box(0, s * 0.32, 0, s * 0.5, 0.04, s * 0.5,
                    new Color(120, 90, 190).getRGB()));
            g.add(isl);
            placed++;
        }
        // Monoliths: tall dark slabs standing on open floor.
        int mons = 2 + rng.nextInt(3);
        placed = 0; tries = 0;
        while (placed < mons && tries++ < 60) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            if (lx == WorldGenerator.MID || lz == WorldGenerator.MID) continue;
            double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
            double mh = wallH * (0.6 + rng.nextDouble() * 0.4);
            Group m = new Group(x, 0, z);
            m.add(new Box(0, mh / 2, 0, 0.28, mh / 2, 0.28, stoneDk));
            m.add(new Box(0, mh - 0.1, 0, 0.36, 0.12, 0.36,
                    new Color(150, 120, 220).getRGB()));   // glowing cap
            weird(m, rng);
            g.add(m);
            placed++;
        }
    }

    // --- Circuit hall (level 3) -------------------------------------------

    /**
     * A machine hall: neon floor traces running along the open aisles, and glowing
     * pylons on the {@link WorldGenerator#applyCircuit} lattice cells (the solid
     * grid points) that read as light columns.
     */
    private void circuit(Group g, int ccx, int ccz, Random rng) {
        int neon = new Color(60, 200, 255).getRGB();
        int neon2 = new Color(90, 255, 170).getRGB();
        int column = new Color(30, 60, 84).getRGB();
        // Neon traces along the mid cross.
        for (int i = 1; i < WorldGenerator.CHUNK - 1; i++) {
            if (!solidAt(ccx, ccz, i, WorldGenerator.MID))
                g.add(new Plane((i + 0.5) * c, 0.03, (WorldGenerator.MID + 0.5) * c,
                        c, c * 0.16, 1, rng.nextBoolean() ? neon : neon2));
            if (!solidAt(ccx, ccz, WorldGenerator.MID, i))
                g.add(new Plane((WorldGenerator.MID + 0.5) * c, 0.03, (i + 0.5) * c,
                        c * 0.16, c, 1, rng.nextBoolean() ? neon : neon2));
        }
        // Glowing pylons where the generator left a solid lattice cell.
        for (int i = 3; i < WorldGenerator.CHUNK - 2; i += 4)
            for (int j = 3; j < WorldGenerator.CHUNK - 2; j += 4) {
                if (!solidAt(ccx, ccz, i, j)) continue;   // a lattice post
                double x = (i + 0.5) * c, z = (j + 0.5) * c;
                double ph = wallH * (0.7 + rng.nextDouble() * 0.3);
                g.add(new Box(x, ph / 2, z, 0.18, ph / 2, 0.18, column));
                g.add(new Box(x, ph + 0.08, z, 0.26, 0.10, 0.26,
                        rng.nextBoolean() ? neon : neon2));   // glowing head
                g.add(new LightSource(x, ph + 0.2, z, 0.28,
                        rng.nextBoolean() ? neon : neon2).setRange(0).setIntensity(0));
            }
    }

    // --- The crypt (level 3): statues, ghost windows, dead staircases, fires ---

    // Cold stone + a pale spectral glow + burnt wood/ember for the eerie crypt.
    private static final int STONE   = new Color(124, 126, 124).getRGB();
    private static final int STONE_D = new Color(70, 72, 76).getRGB();
    private static final int GHOST   = new Color(150, 205, 190).getRGB(); // window glow
    private static final int WOOD    = new Color(66, 44, 28).getRGB();
    private static final int EMBER   = new Color(220, 90, 30).getRGB();

    /**
     * Furnish a crypt chunk: hooded stone statues standing in the open, pale
     * spectral windows set into the surrounding walls, dead-end staircases that
     * climb a wall and vanish into the ceiling (going nowhere), and — wherever a
     * {@link WorldGenerator#fireAnchorsFor fire anchor} lands — a pile of burning
     * debris (logs; the flickering flame itself is animated by {@link GameWorld}).
     * Everything is deterministic per chunk and only ever dropped on open cells.
     */
    private void crypt(Group g, int ccx, int ccz, Random rng) {
        // 1. Statues on open floor cells, scattered and facing random directions.
        int statues = 2 + rng.nextInt(4);
        int placed = 0, tries = 0;
        while (placed < statues && tries++ < 60) {
            int lx = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int lz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, lx, lz)) continue;
            if (lx == WorldGenerator.MID || lz == WorldGenerator.MID) continue;
            statue(g, (lx + 0.5) * c, (lz + 0.5) * c, rng);
            placed++;
        }

        // 2. Ghost windows: a pale glowing panel set flush against any wall face
        //    that bounds an open cell, so spectral light seems to leak from the
        //    stone. Checked on open cells' four neighbours; only the solid ones get
        //    a window standing just inside the open cell.
        int winBudget = 3 + rng.nextInt(4);
        for (int i = 1; i < WorldGenerator.CHUNK - 1 && winBudget > 0; i++) {
            for (int j = 1; j < WorldGenerator.CHUNK - 1 && winBudget > 0; j++) {
                if (solidAt(ccx, ccz, i, j)) continue;                 // need open cell
                // pick a solid neighbour to "hang" a window on its inner face
                int[][] dirs = { {1, 0}, {-1, 0}, {0, 1}, {0, -1} };
                // shuffle-ish: try in rng order, stop at first solid neighbour
                for (int k = 0; k < 4; k++) {
                    int[] d = dirs[(k + rng.nextInt(4)) % 4];
                    if (!solidAt(ccx, ccz, i + d[0], j + d[1])) continue;
                    double cxw = (i + 0.5) * c, czw = (j + 0.5) * c;
                    ghostWindow(g, cxw, czw, d[0], d[1], rng);
                    winBudget--;
                    break;
                }
            }
        }

        // 3. Dead-end staircases: a flight climbing into a wall and stopping at the
        //    ceiling — it leads nowhere. Placed against a wall adjacent to open floor.
        int stairs = 1 + rng.nextInt(3);
        for (int s = 0; s < stairs; s++) {
            int ox = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            int oz = 1 + rng.nextInt(WorldGenerator.CHUNK - 2);
            if (solidAt(ccx, ccz, ox, oz)) continue;
            if (ox == WorldGenerator.MID || oz == WorldGenerator.MID) continue;
            int[] d = openFacingWall(ccx, ccz, ox, oz, rng);
            if (d == null) continue;
            deadStaircase(g, (ox + 0.5) * c, (oz + 0.5) * c, d[0], d[1], rng);
        }

        // 4. Burning debris piles at each streamed fire anchor (logs + scorched ring;
        //    the flame and its light are added by GameWorld so they can flicker).
        double[] fa = gen.fireAnchorsFor(ccx, ccz);
        double span = WorldGenerator.CHUNK * c;
        for (int i = 0; i + 3 < fa.length; i += 4) {
            firePile(g, fa[i] - ccx * span, fa[i + 1] - ccz * span, fa[i + 2]);
        }

        // Dripping is off-theme here; the crypt is dry, dusty stone.
    }

    /** A hooded stone statue on a plinth; leans slightly via {@link #weird}. */
    private void statue(Group g, double x, double z, Random rng) {
        double ph = 0.5 + rng.nextDouble() * 0.35;              // plinth height
        Group st = new Group(x, 0, z);
        // Square plinth.
        st.add(new Box(0, ph / 2.0, 0, 0.42, ph / 2.0, 0.42, STONE_D));
        double bh = 1.5 + rng.nextDouble() * 0.8;               // body height
        // Robed, slightly tapered body.
        st.add(new Box(0, ph + bh / 2.0, 0, 0.28, bh / 2.0, 0.28, STONE));
        st.add(new Box(0, ph + bh * 0.72, 0, 0.34, bh * 0.20, 0.24, STONE)); // shoulders
        // Hooded head: a dark ellipsoid under a stone cowl.
        st.add(new Ellipsoid(0, ph + bh + 0.12, 0, 0.17, 0.22, 0.17, STONE));
        st.add(new Box(0, ph + bh + 0.02, 0, 0.22, 0.20, 0.22, STONE_D));
        // Two long arms hanging at the sides (the classic somber pose).
        st.add(new Box(-0.30, ph + bh * 0.55, 0, 0.08, bh * 0.32, 0.10, STONE));
        st.add(new Box( 0.30, ph + bh * 0.55, 0, 0.08, bh * 0.32, 0.10, STONE));
        // Face outward: random yaw so they watch different ways.
        st.setRotation(0, rng.nextDouble() * Math.PI * 2, 0);
        weird(st, rng);
        g.add(st);
    }

    /**
     * A tall pale window panel set into the face of a wall. {@code (nx,nz)} is the
     * step from the open cell toward the solid neighbour, so the window is pushed
     * halfway into the wall and oriented to face back out into the open floor. It
     * carries an unlit marker light (range 0) purely so the panel reads as glowing;
     * any real pooling light would be streamed, but here the flat emissive fill is
     * enough to make it look like something is shining from the other side.
     */
    private void ghostWindow(Group g, double cx, double cz, int nx, int nz, Random rng) {
        // Move from the open cell center half a cell toward the wall.
        double px = cx + nx * c * 0.5;
        double pz = cz + nz * c * 0.5;
        double ww = c * (0.42 + rng.nextDouble() * 0.14);       // pane width
        double wh = wallH * (0.5 + rng.nextDouble() * 0.28);    // pane height
        double cy = wallH * 0.52 + rng.nextDouble() * 0.2;      // raised in the wall
        boolean horiz = (nx != 0);                              // wall face is +/- X
        int frame = STONE_D;
        // Stone frame (a slightly larger dark panel behind the glowing pane).
        if (horiz) {
            g.add(new Box(px, cy, pz, 0.06, wh / 2.0 + 0.10, ww / 2.0 + 0.10, frame));
            g.add(new Box(px + nx * 0.02, cy, pz, 0.02, wh / 2.0, ww / 2.0, GHOST));
        } else {
            g.add(new Box(px, cy, pz, ww / 2.0 + 0.10, wh / 2.0 + 0.10, 0.06, frame));
            g.add(new Box(px, cy, pz + nz * 0.02, ww / 2.0, wh / 2.0, 0.02, GHOST));
        }
        // Two thin mullions so it reads as a window, not a hole.
        g.add(new Box(px + (horiz ? 0.03 : 0), cy, pz + (horiz ? 0 : 0.03),
                horiz ? 0.01 : ww * 0.03, wh / 2.0, horiz ? ww * 0.03 : 0.01, frame));
        g.add(new LightSource(px + nx * 0.12, cy, pz + nz * 0.12, 0.12, GHOST)
                .setRange(0).setIntensity(0));                  // cosmetic glow marker
    }

    /**
     * A flight of steps that climbs up to (and slightly into) the ceiling and goes
     * nowhere. The steps rise along {@code (nx,nz)} toward the wall, so the top step
     * disappears under the ceiling — a staircase to no floor above.
     */
    private void deadStaircase(Group g, double bx, double bz, int nx, int nz, Random rng) {
        int steps = 5 + rng.nextInt(4);
        double stepH = (wallH - 0.2) / steps;                   // climbs to ~the ceiling
        double stepRun = c * 0.34;
        double stepW = c * 0.72;
        int stone = rng.nextBoolean() ? STONE : STONE_D;
        Group sc = new Group(bx, 0, bz);
        for (int k = 0; k < steps; k++) {
            // Each step is further into the wall (nx,nz) and higher (k*stepH).
            double px = nx * (k * stepRun + stepRun * 0.5);
            double pz = nz * (k * stepRun + stepRun * 0.5);
            double py = k * stepH + stepH * 0.5;
            if (nx != 0) sc.add(new Box(px, py, pz, stepRun * 0.5, stepH * 0.5, stepW * 0.5, stone));
            else         sc.add(new Box(px, py, pz, stepW * 0.5, stepH * 0.5, stepRun * 0.5, stone));
        }
        // A low side cheek wall for a monumental look.
        sc.setRotation(0, 0, 0);
        g.add(sc);
    }

    /**
     * A small burning debris pile: a scorched floor ring, a couple of criss-crossed
     * log boxes, and a low ember bed. The live, flickering flame is a separate
     * top-level animation owned by {@link GameWorld} at the same anchor; this is the
     * static fuel it sits on. {@code scale} is the fire's size multiplier.
     */
    private void firePile(Group g, double lx, double lz, double scale) {
        double s = c * 0.42 * scale;
        // Scorched ground patch under the fire.
        g.add(new Plane(lx, 0.03, lz, s * 2.2, s * 2.2, 2, new Color(20, 16, 14).getRGB()));
        // A ring of stones like a fire pit.
        for (int a = 0; a < 6; a++) {
            double ang = a / 6.0 * Math.PI * 2;
            g.add(new Box(lx + Math.cos(ang) * s, 0.10, lz + Math.sin(ang) * s,
                    0.14, 0.12, 0.14, STONE_D));
        }
        // Criss-crossed logs (two crossed thin boxes).
        Group logs = new Group(lx, 0.16, lz);
        logs.add(new Box(0, 0, 0, s * 0.9, 0.09, 0.16, WOOD));
        logs.add(new Box(0, 0.10, 0, 0.16, 0.09, s * 0.9, WOOD));
        logs.setRotation(0.1, rng2(lx, lz), 0.08);
        g.add(logs);
        // A dull ember bed that the flame sits on.
        g.add(new Box(lx, 0.24, lz, s * 0.5, 0.06, s * 0.5, EMBER));
    }

    /** Tiny deterministic yaw from a world position (keeps log rotation stable). */
    private static double rng2(double x, double z) {
        long h = (long) (x * 73856093.0) ^ (long) (z * 19349663.0);
        return ((h >>> 40) & 0x7FFFFFF) / (double) 0x7FFFFFF * Math.PI;
    }

    /**
     * Given an open cell, return a unit vector toward one of its solid neighbours
     * (a wall face we can put a window or staircase against), or null if none.
     */
    private int[] openFacingWall(int ccx, int ccz, int i, int j, Random rng) {
        int[][] dirs = { {1, 0}, {-1, 0}, {0, 1}, {0, -1} };
        int start = rng.nextInt(4);
        for (int k = 0; k < 4; k++) {
            int[] d = dirs[(start + k) % 4];
            if (solidAt(ccx, ccz, i + d[0], j + d[1])) return d;
        }
        return null;
    }

    // --- Small decals (flat ground features) -------------------------------

    private void roadDecal(Group g, int lx, int lz, boolean horiz) {
        double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
        double w = horiz ? c : c * 0.66;
        double d = horiz ? c * 0.66 : c;
        g.add(new Plane(x, 0.02, z, w, d, 1, ASPHALT));
    }

    private void dash(Group g, int lx, int lz, boolean horiz) {
        double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
        if (horiz) g.add(new Plane(x, 0.03, z, c * 0.42, c * 0.10, 1, ROADLINE));
        else       g.add(new Plane(x, 0.03, z, c * 0.10, c * 0.42, 1, ROADLINE));
    }

    private void walkDecal(Group g, int lx, int lz) {
        double x = (lx + 0.5) * c, z = (lz + 0.5) * c;
        g.add(new Plane(x, 0.05, z, c * 0.9, c * 0.9, 1, WALK));
    }

    // --- Helpers -----------------------------------------------------------

    private boolean overlapsStreet(int cx, int cz, int streetX, int streetZ) {
        return cx == streetX || cz == streetZ || (cx + 1) == streetX || (cz + 1) == streetZ;
    }

    /** True if the LOCAL cell (lx,lz) of chunk (ccx,ccz) is a solid wall. */
    private boolean solidAt(int ccx, int ccz, int lx, int lz) {
        if (lx < 0 || lz < 0 || lx >= WorldGenerator.CHUNK || lz >= WorldGenerator.CHUNK)
            return true;
        return gen.isSolid(ccx * WorldGenerator.CHUNK + lx, ccz * WorldGenerator.CHUNK + lz);
    }
}
