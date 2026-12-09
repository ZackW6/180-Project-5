package renderer3d;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.MemoryImageSource;
import java.util.ArrayList;
import java.util.List;

/**
 * 3D wireframe renderer. Sets up a JFrame, handles player input, runs a
 * game loop, and delegates each scene object's drawing to that object's
 * own {@link SceneObject#render(Graphics2D, RenderContext)} method.
 */
public class Renderer {
    // One persistent window + panel + timer for the whole session. A level change
    // reuses them (see swapToLevel) instead of opening a new JFrame, so the OS
    // mouse pointer-lock survives the transition and play feels seamless.
    private final JFrame frame;
    private final RenderPanel panel;
    // These three ARE replaced on a level change. Advancing builds a brand-new
    // Player + GameWorld + RenderContext together (the same trio a cold launch
    // makes, which is what lets a swapped-to level animate its drips and stream
    // new chunks) but installs them into THIS Renderer's existing frame. The mouse
    // and key listeners plus the game-loop timer all read these fields, so simply
    // reassigning them retargets the whole running game to the new level.
    private Player player;
    private World world;
    private RenderContext ctx;
    // Reused accumulator for the single global depth-sorted pass.
    private final List<RenderContext.Poly> allPolys = new ArrayList<>();

    // Last uncaught error from the world-update portion of a frame. Kept so the
    // HUD can surface a generation fault (which previously just froze the screen)
    // instead of silently stopping animation. null when the last frame was clean.
    private volatile String lastFrameError = null;

    // This instance's animation loop. Held as a field so a level transition can
    // stop it before tearing this game instance down (see restartWithLevel).
    private javax.swing.Timer timer;
    // Guards against starting two restarts from the same exit trigger.
    private boolean restarting = false;

    private static final int WIDTH = 1200;
    private static final int HEIGHT = 800;
    private static final double FOV = 1.2; // field of view in radians
    // Player eye height (matches TestWorld). Used when booting a fresh level so the
    // player is placed on a guaranteed-open spawn cell.
    private static final double EYE_HEIGHT = 1.6;

    // Seed this game instance was booted with; carried into the next level on a
    // restart so level progression stays reproducible (same seed every level).
    private final long gameSeed;

    // Pointer-lock state
    private Robot robot;
    private boolean mouseLocked = false;
    private Cursor lockedCursor;   // fully transparent cursor used while locked
    private Cursor normalCursor = Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR);

    public Renderer(Player initialPlayer, World initialWorld) {
        // NOTE: the constructor parameters are deliberately named differently from
        // the fields. The mouse/key listeners and the game-loop Timer below are
        // created inside this constructor, so if a parameter shared a name with a
        // field, those closures would capture the (effectively-final) parameter and
        // keep driving the ORIGINAL objects even after swapToLevel reassigns the
        // field. Using distinct names makes every closure reference the FIELD, so a
        // level swap that reassigns player/world/ctx takes effect immediately.
        this.player = initialPlayer;
        this.world = initialWorld;
        this.gameSeed = (initialWorld instanceof GameWorld) ? ((GameWorld) initialWorld).getSeed() : 0L;
        // Cold-boot setup, identical for the starting level and every advanced-to
        // level: a brand-new RenderContext + primed streaming window + fresh lights.
        this.ctx = new RenderContext(initialPlayer, WIDTH, HEIGHT, FOV);
        initialWorld.update(initialPlayer.getX(), initialPlayer.getZ());
        initialWorld.syncLights(ctx);

        frame = new JFrame("3D Renderer");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        panel = new RenderPanel();
        panel.setPreferredSize(new Dimension(WIDTH, HEIGHT));
        panel.setFocusable(true);
        frame.add(panel);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        try {
            robot = new Robot();
        } catch (AWTException e) {
            System.err.println("Robot unavailable; mouse-look disabled: " + e.getMessage());
        }

        // Build a fully transparent 1x1 cursor so the mouse is hidden while locked.
        Toolkit tk = Toolkit.getDefaultToolkit();
        lockedCursor = tk.createCustomCursor(
                tk.createImage(new MemoryImageSource(1, 1, new int[]{0}, 0, 1)),
                new Point(0, 0), "locked");

        // Click inside the game to capture the mouse; Escape releases it.
        panel.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!mouseLocked) {
                    lockMouse();
                }
            }
        });

        panel.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                if (!mouseLocked) return;
                // Compare the cursor's on-screen position to the lock center
                // (panel-relative center, converted to screen coordinates) so
                // the delta is measured in real pixels, then snap it back.
                Point origin = panel.getLocationOnScreen();
                int centerX = origin.x + WIDTH / 2;
                int centerY = origin.y + HEIGHT / 2;
                double dx = e.getXOnScreen() - centerX;
                double dy = e.getYOnScreen() - centerY;
                if (dx != 0 || dy != 0) {
                    player.look(dx, dy);
                    if (robot != null) robot.mouseMove(centerX, centerY);
                }
            }
        });

        panel.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    unlockMouse();
                    return;
                }
                // 'n' skips to the next level (debug/progression aid) without
                // needing to find an exit portal.
                if (e.getKeyCode() == KeyEvent.VK_N) {
                    skipLevel();
                    return;
                }
                player.keyPressed(e.getKeyCode());
            }
            @Override
            public void keyReleased(KeyEvent e) {
                player.keyReleased(e.getKeyCode());
            }
        });

        // Game loop at ~60 FPS. Movement uses real delta time so the player
        // moves at a constant world speed even when a frame takes longer
        // (e.g. when looking at many objects), instead of slowing down.
        final long[] lastNanos = { System.nanoTime() };
        this.timer = new javax.swing.Timer(16, e -> {
            long now = System.nanoTime();
            double dt = (now - lastNanos[0]) / 1_000_000_000.0;
            lastNanos[0] = now;
            if (dt > 0.1) dt = 0.1;     // clamp huge pauses (tab switched, GC)
            player.update(dt);
            checkCollisions();
            // Streaming + animation + lighting run inside a guard so that a single
            // bad frame (e.g. one chunk that throws) can no longer freeze the whole
            // game. Previously an exception here skipped tick() and repaint(), which
            // is exactly why drips stopped moving and new chunks never appeared while
            // the player could still walk. We always fall through to repaint().
            try {
                // Stream maze chunks in/out around the player AFTER movement so the
                // window is centered on where the player ended up this frame.
                world.update(player.getX(), player.getZ());
                // Anti-void safety net: if the player slipped outside the loaded
                // window (e.g. onto a failed chunk), pull them back to solid ground.
                double[] clamped = world.clampToLoaded(player.getX(), player.getZ());
                if (clamped[0] != player.getX() || clamped[1] != player.getZ()) {
                    player.setPosition(clamped[0], player.getY(), clamped[1]);
                }
                world.tick(dt);           // advance animated props (water drips, ...)
                world.syncLights(ctx);
                // If the player walked into an exit portal, descend to the next level.
                maybeAdvanceLevel();
                lastFrameError = null;
            } catch (Throwable t) {
                lastFrameError = t.getClass().getSimpleName() + ": " + t.getMessage();
                System.err.println("Renderer frame error: " + lastFrameError);
                t.printStackTrace();
            }
            panel.repaint();
        });
        timer.start();

        panel.requestFocusInWindow();
    }

    /** Hide the cursor, snap it to the panel center, and start capturing deltas. */
    private void lockMouse() {
        mouseLocked = true;
        panel.setCursor(lockedCursor);
        panel.requestFocusInWindow();
        centerCursor();
    }

    /** Release the cursor back to the OS and restore its visibility. */
    private void unlockMouse() {
        mouseLocked = false;
        panel.setCursor(normalCursor);
    }

    /** Warp the OS cursor to the middle of the render panel. */
    private void centerCursor() {
        if (robot == null) return;
        Point origin = panel.getLocationOnScreen();
        robot.mouseMove(origin.x + WIDTH / 2, origin.y + HEIGHT / 2);
    }

    /**
     * Resolve collisions between the player's body and the streamed maze walls.
     * The Player is a {@link Character}, so it owns a human-sized ellipsoid
     * collider and does the inflated multi-sample ejection itself (each shape
     * only knows how to eject a single point). Only loaded chunks are tested.
     */
    private void checkCollisions() {
        player.resolveCollisions(world.getColliders());
    }

    /**
     * If the current {@link GameWorld} reports its exit was reached, advance to the
     * next level in place (see {@link #swapToLevel}). No-op for worlds with no exit
     * (e.g. {@link StaticWorld}) or for the final level.
     */
    private void maybeAdvanceLevel() {
        if (!(world instanceof GameWorld)) return;
        if (((GameWorld) world).isExitReached()) swapToLevel("Reached exit of");
    }

    /**
     * Skip to the next level on demand (bound to the 'n' key), regardless of whether
     * an exit portal was found. No-op on the final level or for non-GameWorld worlds.
     */
    private void skipLevel() {
        swapToLevel("Skipped out of");
    }

    /**
     * Advance to the next level WITHOUT opening a new window. It rebuilds the exact
     * same trio a cold launch (see TestWorld.main) builds — a brand-new
     * {@link GameWorld} for the next themed level at the same seed, a brand-new
     * {@link Player} on a guaranteed-open spawn, and a brand-new {@link RenderContext}
     * wired to that new player — but installs them into THIS Renderer's existing
     * {@link #frame}/{@link #panel}/{@link #timer} by reassigning the fields.
     * <p>
     * Replacing the objects outright (rather than mutating the running world/context)
     * is what preserves the behavior that made advanced-to levels animate their water
     * drips and stream new chunks like the first level. Because the mouse and key
     * listeners and the game-loop timer all read these fields, reassigning them
     * retargets the whole running game to the new level on the very next frame. The
     * window is never disposed, so the OS pointer-lock survives and play is seamless.
     * Runs on the Swing EDT (from the timer or a key event), so field swaps are safe.
     * The {@code reason} prefix labels the console line.
     */
    private void swapToLevel(String reason) {
        if (restarting) return;                       // one transition at a time
        if (!(world instanceof GameWorld)) return;
        GameWorld gw = (GameWorld) world;

        Level next = nextLevel(gw.getLevel());
        if (next == null) return;                     // already on the final level
        restarting = true;

        System.out.println(reason + " " + gw.levelName() + " -> loading " + next.name());

        // Boot the next level cold: a new world, a new player on a fresh spawn, and
        // a new render context bound to that new player, exactly as a direct launch
        // would. Then prime its streaming window and lights before we make it live.
        GameWorld ngw = new GameWorld(gameSeed, next);
        double[] spawn = ngw.getGenerator().findSpawn();
        Player nplayer = new Player(spawn[0], EYE_HEIGHT, spawn[1]);
        RenderContext nctx = new RenderContext(nplayer, WIDTH, HEIGHT, FOV);
        ngw.update(nplayer.getX(), nplayer.getZ());
        ngw.syncLights(nctx);

        // Retarget the SAME window/listeners/timer onto the freshly-booted game.
        // The current frame is mid-loop (this is called from the timer callback or a
        // key handler); after we return, the loop keeps running and simply picks up
        // the new fields on the next iteration. Reset transient per-level state so the
        // new level starts clean, and re-grab input focus on the same panel.
        this.player = nplayer;
        this.world = ngw;
        this.ctx = nctx;
        this.allPolys.clear();
        this.lastFrameError = null;
        this.restarting = false;
        panel.requestFocusInWindow();
    }

    /**
     * The game's level progression chain. A level appears here only if it leads
     * onward; the final level returns {@code null} so play just continues. To add a
     * third level, append a matching line (and give the previous one an exitChance).
     */
    private static Level nextLevel(Level cur) {
        if (cur == null) return null;
        if (Level.neighborhood().name().equals(cur.name())) return Level.serviceTunnels();
        if (Level.serviceTunnels().name().equals(cur.name())) return Level.theHollow();
        // Extend the chain here for a level 4, e.g.:
        //   if (Level.theHollow().name().equals(cur.name())) return Level.<next>();
        return null;
    }

    /** Draw the world coordinate axes at the origin. */
    private void drawAxes(Graphics2D g2) {
        double len = 3;
        ctx.drawWorldLine(g2, 0, 0, 0, len, 0, 0, new Color(220, 60, 60));  // X red
        ctx.drawWorldLine(g2, 0, 0, 0, 0, len, 0, new Color(60, 220, 60));   // Y green
        ctx.drawWorldLine(g2, 0, 0, 0, 0, 0, len, new Color(60, 60, 220));   // Z blue
    }

    private void drawCrosshair(Graphics2D g2) {
        g2.setColor(Color.WHITE);
        int cx = WIDTH / 2, cy = HEIGHT / 2;
        g2.drawLine(cx - 10, cy, cx + 10, cy);
        g2.drawLine(cx, cy - 10, cx, cy + 10);
    }

    private void drawHUD(Graphics2D g2) {
        // Gather lines first so the panel box can grow to fit them (a generation
        // fault adds lines to describe(), plus the frame-error line below).
        java.util.List<String> lines = new ArrayList<>();
        lines.add(String.format("Player: (%.2f, %.2f, %.2f)",
                player.getX(), player.getY(), player.getZ()));
        lines.add(String.format("Yaw: %.2f  Pitch: %.2f",
                player.getYaw(), player.getPitch()));
        // World owns its own status line(s) (seed/chunks/feature, or object counts).
        for (String line : world.describe().split("\n")) lines.add(line);
        boolean errored = lastFrameError != null;
        if (errored) lines.add("[!] frame: " + lastFrameError);

        g2.setColor(new Color(0, 0, 0, 170));
        g2.fillRect(8, 8, 360, 18 + lines.size() * 18);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Monospaced", Font.PLAIN, 13));
        int ty = 28;
        for (int i = 0; i < lines.size(); i++) {
            // Paint the trailing error line(s) in red so they stand out.
            if (errored && i == lines.size() - 1) g2.setColor(new Color(255, 90, 90));
            g2.drawString(lines.get(i), 16, ty); ty += 18;
        }

        g2.setColor(new Color(180, 180, 180));
        String hint = mouseLocked
                ? "WASD to move | Look with mouse | N to skip level | ESC to release mouse"
                : "WASD to move | Click to capture mouse | N to skip level";
        g2.drawString(hint, WIDTH - 470, HEIGHT - 12);
    }

    /** Inner panel that paints the frame; objects draw themselves. */
    private class RenderPanel extends JPanel {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                                RenderingHints.VALUE_ANTIALIAS_ON);

            // Gather every baked face from every solid object and rasterize them
            // in ONE software z-buffered pass. The per-pixel depth test gives
            // exact occlusion (fixes the overlap artifacts), and this blit also
            // paints the background, so it runs before any line/HUD overlays.
            allPolys.clear();
            for (SceneObject obj : world.getRenderObjects()) {
                allPolys.addAll(obj.getPolys(ctx));
            }
            ctx.drawPolygons(g2, allPolys);

            // Overlays drawn on top of the resolved image. render() is a no-op
            // for solid shapes but lets Groups recursively draw custom markers.
            drawAxes(g2);
            for (SceneObject obj : world.getRenderObjects()) {
                obj.render(g2, ctx);
            }

            drawCrosshair(g2);
            drawHUD(g2);
        }
    }
}
