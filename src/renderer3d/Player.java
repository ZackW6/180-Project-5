package renderer3d;

import java.awt.event.KeyEvent;

/**
 * Player with position, view orientation (yaw/pitch), WASD movement, and mouse-look.
 * Movement is locked to the XZ plane (Y is up).
 *
 * The forward direction is (sin(yaw), 0, cos(yaw)) and the right direction is
 * (cos(yaw), 0, -sin(yaw)), matching RenderContext's projection convention.
 */
public class Player {
    // Position in world space
    private double x, y, z;
    // View orientation
    private double yaw;    // rotation around Y axis (left/right)
    private double pitch;  // rotation around X axis (up/down)
    // Movement (moveSpeed is in world units per SECOND; scaled by delta time)
    private double moveSpeed = 5.0;
    private double mouseSensitivity = 0.0025;
    // Input state
    private boolean w, a, s, d;

    public Player(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = 0;
        this.pitch = 0;
    }

    /**
     * Rotate the view by a raw mouse-pixel delta (positive dx = mouse moved
     * right, positive dy = mouse moved down). The Renderer is responsible for
     * pointer-lock; this only consumes the delta.
     */
    public void look(double dx, double dy) {
        yaw += dx * mouseSensitivity;
        pitch += dy * mouseSensitivity;
        // Clamp pitch to avoid flipping
        pitch = Math.max(-Math.PI / 2 + 0.01, Math.min(Math.PI / 2 - 0.01, pitch));
    }

    /**
     * Update position based on key input. Movement is on the XZ plane and is
     * scaled by {@code dt} (seconds since the last update) so the player moves
     * at a constant world speed regardless of the frame rate. When rendering
     * slows (e.g. looking at many objects), a larger dt keeps movement speed
     * unchanged instead of making it crawl.
     */
    public void update(double dt) {
        double speed = moveSpeed * dt;   // distance to travel this frame
        double dx = 0, dz = 0;
        // Forward/backward along the yaw direction (sin, cos)
        if (w) { dx += Math.sin(yaw) * speed; dz += Math.cos(yaw) * speed; }
        if (s) { dx -= Math.sin(yaw) * speed; dz -= Math.cos(yaw) * speed; }
        // Strafe along the right direction (cos, -sin); D = right, A = left
        if (d) { dx += Math.cos(yaw) * speed;  dz -= Math.sin(yaw) * speed; }
        if (a) { dx -= Math.cos(yaw) * speed;  dz += Math.sin(yaw) * speed; }
        x += dx;
        z += dz;
        // Y is locked (no vertical movement)
    }

    public void keyPressed(int keyCode) {
        switch (keyCode) {
            case KeyEvent.VK_W: case KeyEvent.VK_UP: w = true; break;
            case KeyEvent.VK_S: case KeyEvent.VK_DOWN: s = true; break;
            case KeyEvent.VK_A: case KeyEvent.VK_LEFT: a = true; break;
            case KeyEvent.VK_D: case KeyEvent.VK_RIGHT: d = true; break;
        }
    }

    public void keyReleased(int keyCode) {
        switch (keyCode) {
            case KeyEvent.VK_W: case KeyEvent.VK_UP: w = false; break;
            case KeyEvent.VK_S: case KeyEvent.VK_DOWN: s = false; break;
            case KeyEvent.VK_A: case KeyEvent.VK_LEFT: a = false; break;
            case KeyEvent.VK_D: case KeyEvent.VK_RIGHT: d = false; break;
        }
    }

    // --- Getters & Setters ---
    public double getX() { return x; }
    public double getY() { return y; }
    public double getZ() { return z; }
    public double getYaw() { return yaw; }
    public double getPitch() { return pitch; }

    public void setPosition(double x, double y, double z) {
        this.x = x; this.y = y; this.z = z;
    }

    public void setMoveSpeed(double speed) { this.moveSpeed = speed; }
    public void setMouseSensitivity(double sens) { this.mouseSensitivity = sens; }

    /**
     * Get the forward direction vector of the player's view.
     */
    public double[] getForward() {
        return new double[]{
            Math.sin(yaw) * Math.cos(pitch),
            Math.sin(pitch),
            Math.cos(yaw) * Math.cos(pitch)
        };
    }

    /**
     * Check if this player collides with any scene object.
     */
    public boolean collidesWith(SceneObject obj) {
        return obj.collidesWith(x, y, z);
    }

    @Override
    public String toString() {
        return String.format("Player at (%.1f,%.1f,%.1f) yaw=%.2f pitch=%.2f",
                x, y, z, yaw, pitch);
    }
}
