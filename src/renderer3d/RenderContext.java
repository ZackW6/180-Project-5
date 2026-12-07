package renderer3d;

import java.awt.*;

/**
 * Provides projection and drawing utilities to SceneObject.render().
 * Each object uses this context to draw itself on the Graphics2D canvas.
 */
public class RenderContext {
    private final Player player;
    private final int width;
    private final int height;
    private final double fov;
    private static final double NEAR_CLIP = 0.1;

    public RenderContext(Player player, int width, int height, double fov) {
        this.player = player;
        this.width = width;
        this.height = height;
        this.fov = fov;
    }

    public Player getPlayer() { return player; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }

    /**
     * Projects a world-space point to screen-space coordinates.
     * Returns {screenX, screenY, depth} or null if behind camera.
     */
    public double[] project(double wx, double wy, double wz) {
        double dx = wx - player.getX();
        double dy = wy - player.getY();
        double dz = wz - player.getZ();

        // Rotate by inverse yaw (around Y axis)
        double cosYaw = Math.cos(-player.getYaw());
        double sinYaw = Math.sin(-player.getYaw());
        double x1 = dx * cosYaw + dz * sinYaw;
        double z1 = -dx * sinYaw + dz * cosYaw;

        // Rotate by inverse pitch (around X axis)
        double cosPitch = Math.cos(-player.getPitch());
        double sinPitch = Math.sin(-player.getPitch());
        double y2 = dy * cosPitch - z1 * sinPitch;
        double z2 = dy * sinPitch + z1 * cosPitch;

        if (z2 < NEAR_CLIP) return null;

        double scale = height / (2.0 * Math.tan(fov / 2.0));
        double sx = width / 2.0 + (x1 / z2) * scale;
        double sy = height / 2.0 - (y2 / z2) * scale;

        return new double[]{ sx, sy, z2 };
    }

    /**
     * Draws a line between two world-space points with depth-based fading.
     */
    public void drawWorldLine(Graphics2D g2, double x1, double y1, double z1,
                              double x2, double y2, double z2, Color baseColor) {
        double[] p1 = project(x1, y1, z1);
        double[] p2 = project(x2, y2, z2);
        if (p1 == null || p2 == null) return;

        double avgDepth = (p1[2] + p2[2]) / 2.0;
        float fade = (float) Math.max(0.0, Math.min(1.0, 1.0 - avgDepth / 80.0));
        int r = (int) (baseColor.getRed() * fade);
        int gr = (int) (baseColor.getGreen() * fade);
        int b = (int) (baseColor.getBlue() * fade);
        g2.setColor(new Color(Math.max(r, 20), Math.max(gr, 20), Math.max(b, 20)));
        g2.drawLine((int) p1[0], (int) p1[1], (int) p2[0], (int) p2[1]);
    }
}
