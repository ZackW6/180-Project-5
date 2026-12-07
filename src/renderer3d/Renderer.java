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
    private final JFrame frame;
    private final RenderPanel panel;
    private final Player player;
    private final List<SceneObject> objects;
    private final RenderContext ctx;
    // Reused accumulator for the single global depth-sorted pass.
    private final List<RenderContext.Poly> allPolys = new ArrayList<>();

    private static final int WIDTH = 1200;
    private static final int HEIGHT = 800;
    private static final double FOV = 1.2; // field of view in radians

    // Pointer-lock state
    private Robot robot;
    private boolean mouseLocked = false;
    private Cursor lockedCursor;   // fully transparent cursor used while locked
    private Cursor normalCursor = Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR);

    public Renderer(Player player, List<SceneObject> objects) {
        this.player = player;
        this.objects = objects;
        this.ctx = new RenderContext(player, WIDTH, HEIGHT, FOV);

        // Register EVERY light in the scene (including those nested inside
        // composite Groups) as a colored point light driving the baked shading.
        registerLights();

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
        Timer timer = new Timer(16, e -> {
            long now = System.nanoTime();
            double dt = (now - lastNanos[0]) / 1_000_000_000.0;
            lastNanos[0] = now;
            if (dt > 0.1) dt = 0.1;     // clamp huge pauses (tab switched, GC)
            player.update(dt);
            checkCollisions();
            panel.repaint();
        });
        timer.start();

        panel.requestFocusInWindow();
    }

    /**
     * Recursively collect every LightSource (including those nested inside
     * Groups) and register it with the render context. If the scene has no
     * lights, the single default overhead light remains in effect.
     */
    private void registerLights() {
        List<LightSource> found = new ArrayList<>();
        for (SceneObject obj : objects) obj.collectLights(found);
        if (found.isEmpty()) return;      // keep the default light
        ctx.clearLights();
        for (LightSource l : found) {
            double[] wp = l.getWorldPosition();
            ctx.addLight(wp[0], wp[1], wp[2],
                    l.getRange(), l.getIntensity(), l.getColor());
        }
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
     * Resolve collisions between the player's body and the scene. The Player is
     * a {@link Character}, so it owns a human-sized ellipsoid collider and does
     * the inflated multi-sample ejection itself (each shape only knows how to
     * eject a single point). This keeps the head/eyes a realistic distance clear
     * of walls instead of phasing through them.
     */
    private void checkCollisions() {
        player.resolveCollisions(objects);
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
        g2.setColor(new Color(0, 0, 0, 170));
        g2.fillRect(8, 8, 340, 130);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Monospaced", Font.PLAIN, 13));
        int ty = 28;
        g2.drawString(String.format("Player: (%.2f, %.2f, %.2f)",
                player.getX(), player.getY(), player.getZ()), 16, ty); ty += 18;
        g2.drawString(String.format("Yaw: %.2f  Pitch: %.2f",
                player.getYaw(), player.getPitch()), 16, ty); ty += 18;
        g2.drawString(String.format("Objects in scene: %d", objects.size()), 16, ty); ty += 18;

        for (SceneObject obj : objects) {
            double dist = obj.distanceTo(player.getX(), player.getY(), player.getZ());
            if (dist < 15) {
                g2.drawString(String.format("  %s d=%.1f", obj.toString(), dist), 16, ty);
                ty += 16;
                if (ty > 130) break;
            }
        }

        g2.setColor(new Color(180, 180, 180));
        String hint = mouseLocked
                ? "WASD to move | Look with mouse | ESC to release mouse"
                : "WASD to move | Click to capture mouse";
        g2.drawString(hint, WIDTH - 360, HEIGHT - 12);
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
            for (SceneObject obj : objects) {
                allPolys.addAll(obj.getPolys(ctx));
            }
            ctx.drawPolygons(g2, allPolys);

            // Overlays drawn on top of the resolved image. render() is a no-op
            // for solid shapes but lets Groups recursively draw nested LightSource
            // markers.
            drawAxes(g2);
            for (SceneObject obj : objects) {
                obj.render(g2, ctx);
            }

            drawCrosshair(g2);
            drawHUD(g2);
        }
    }
}
