package renderer3d;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Provides projection, lighting, and a single global polygon pipeline used by
 * every {@link SceneObject}.
 *
 * Rendering model (optimized for many objects + correct occlusion):
 *  - Each face is "baked" once into a {@link Poly}: its world vertices, outward
 *    surface normal, centroid, and shaded fill color are computed a single time
 *    (geometry and the light are static), so no lighting math runs per frame.
 *  - Every frame, {@link #drawPolygons} rasterizes ALL faces of ALL objects into
 *    a software framebuffer using a per-pixel Z-BUFFER. This gives exact
 *    occlusion (nearer faces always win at every pixel) which painter's
 *    algorithm cannot guarantee, and it is faster than anti-aliased
 *    Graphics2D polygon fills. Faces crossing the near plane are CLIPPED
 *    (Sutherland-Hodgman) instead of dropped, so geometry no longer vanishes
 *    at the screen edges/corners.
 */
public class RenderContext {
    private final Player player;
    private final int width;
    private final int height;
    private final double fov;
    private static final double NEAR_CLIP = 0.1;

    // Fake wide-FOV overscan: scale < 1 zooms the projection out a little so a
    // bit more scene is drawn past the visible frame, helping fill the corners.
    private double overscan = 0.86;

    // Point lights used for baked per-face shading. Many lights are supported;
    // each contributes colored Lambert + distance falloff, summed at bake time.
    private final List<Light> lights = new ArrayList<>();
    private int lightVersion = 0;    // bumped whenever the light set changes
    private double ambient = 0.18;   // base brightness so unlit faces aren't pure black
    // Fallback light (kept for the single-light API / default shading).
    private double lightX = 0, lightY = 12, lightZ = 0;
    private double lightRange = 55;  // default distance over which a light fades
    private boolean useDefaultLight = true;

    // Per-frame cached camera transform (recomputed at the start of each pass).
    private double cCosYaw, cSinYaw, cCosPitch, cSinPitch, cScale;
    private double cEyeX, cEyeY, cEyeZ;

    // Background color cleared into the framebuffer each frame.
    private int bgRGB = new Color(10, 10, 20).getRGB();

    // Software framebuffer (allocated lazily to match width/height).
    private BufferedImage framebuffer;
    private int[] pixels;
    private float[] depth;

    // Scratch buffers for camera-space clipping (a convex n-gon clipped against
    // one plane yields at most n+1 vertices). Faces here have <= 4 vertices.
    private final double[] camAx = new double[16];
    private final double[] camAy = new double[16];
    private final double[] camAz = new double[16];
    private final double[] camBx = new double[16];
    private final double[] camBy = new double[16];
    private final double[] camBz = new double[16];
    // Screen-space results.
    private final double[] sxs = new double[16];
    private final double[] sys = new double[16];
    private final double[] invzs = new double[16];

    public RenderContext(Player player, int width, int height, double fov) {
        this.player = player;
        this.width = width;
        this.height = height;
        this.fov = fov;
    }

    public Player getPlayer() { return player; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }

    /** Set the overscan projection scale (< 1 = render wider/fake extra FOV). */
    public void setOverscan(double s) { this.overscan = s; }

    /** Set the scene background color (cleared each frame). */
    public void setBackground(int rgb) { this.bgRGB = rgb; }

    // --- Lighting ---------------------------------------------------------

    /**
     * Register an additional point light. The shaded bake is invalidated by
     * bumping {@link #getLightVersion()} so objects re-bake with the new set.
     */
    public void addLight(double lx, double ly, double lz,
                         double range, double intensity, int rgb) {
        Light l = new Light();
        l.x = lx; l.y = ly; l.z = lz;
        l.range = range; l.intensity = intensity; l.rgb = rgb;
        lights.add(l);
        useDefaultLight = false;
        lightVersion++;
    }

    /** Remove all registered lights (restores the single default light). */
    public void clearLights() {
        lights.clear();
        useDefaultLight = true;
        lightVersion++;
    }

    /** Bump when the light set changes so cached bakes are known-stale. */
    public void invalidateLights() { lightVersion++; }

    /** Monotonic counter identifying the current light configuration. */
    public int getLightVersion() { return lightVersion; }

    /** Set the point-light position in world space (legacy single-light API). */
    public void setLightPosition(double lx, double ly, double lz) {
        this.lightX = lx; this.lightY = ly; this.lightZ = lz;
        if (useDefaultLight) lightVersion++;
    }
    public double getLightX() { return lightX; }
    public double getLightY() { return lightY; }
    public double getLightZ() { return lightZ; }

    /** Set the default single-light falloff range (bumps the bake if active). */
    public void setDefaultLightRange(double range) {
        this.lightRange = range;
        if (useDefaultLight) lightVersion++;
    }

    public void setAmbient(double a) { this.ambient = a; }
    public double getAmbient() { return ambient; }

    // --- Projection -------------------------------------------------------

    /**
     * Projects a world-space point to screen-space coordinates.
     * Returns {screenX, screenY, depth} or null if behind the near clip.
     */
    public double[] project(double wx, double wy, double wz) {
        double dx = wx - player.getX();
        double dy = wy - player.getY();
        double dz = wz - player.getZ();

        double cosYaw = Math.cos(-player.getYaw());
        double sinYaw = Math.sin(-player.getYaw());
        double x1 = dx * cosYaw + dz * sinYaw;
        double z1 = -dx * sinYaw + dz * cosYaw;

        double cosPitch = Math.cos(-player.getPitch());
        double sinPitch = Math.sin(-player.getPitch());
        double y2 = dy * cosPitch - z1 * sinPitch;
        double z2 = dy * sinPitch + z1 * cosPitch;

        if (z2 < NEAR_CLIP) return null;
        double scale = (height / (2.0 * Math.tan(fov / 2.0))) * overscan;
        double sx = width / 2.0 + (x1 / z2) * scale;
        double sy = height / 2.0 - (y2 / z2) * scale;
        return new double[]{ sx, sy, z2 };
    }

    /** Draws a line between two world-space points with depth-based fading. */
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

    // --- Baking -----------------------------------------------------------

    /**
     * Bake a world-space convex polygon into a {@link Poly} with its shading
     * precomputed. The surface normal is derived from the first three vertices
     * and oriented away from (centerX, centerY, centerZ) so callers need not
     * maintain consistent winding. Light-dependent color is computed once.
     */
    public Poly bakeFace(Color base, double[][] world,
                         double centerX, double centerY, double centerZ) {
        int n = world.length;
        Poly p = new Poly(n);
        double cx = 0, cy = 0, cz = 0;
        for (int i = 0; i < n; i++) {
            p.wx[i] = world[i][0]; p.wy[i] = world[i][1]; p.wz[i] = world[i][2];
            cx += world[i][0]; cy += world[i][1]; cz += world[i][2];
        }
        cx /= n; cy /= n; cz /= n;
        p.cx = cx; p.cy = cy; p.cz = cz;

        // Normal from two edges (v0->v1) x (v0->v2).
        double ax = p.wx[1] - p.wx[0], ay = p.wy[1] - p.wy[0], az = p.wz[1] - p.wz[0];
        double bx = p.wx[2] - p.wx[0], by = p.wy[2] - p.wy[0], bz = p.wz[2] - p.wz[0];
        double nx = ay * bz - az * by;
        double ny = az * bx - ax * bz;
        double nz = ax * by - ay * bx;
        double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < 1e-9) { p.fillRGB = base.getRGB(); return p; }
        nx /= nl; ny /= nl; nz /= nl;

        // Orient outward relative to the object's center.
        double ox = cx - centerX, oy = cy - centerY, oz = cz - centerZ;
        if (nx * ox + ny * oy + nz * oz < 0) { nx = -nx; ny = -ny; nz = -nz; }
        p.nx = nx; p.ny = ny; p.nz = nz;

        // Sum colored Lambert + distance falloff from every light, baked once.
        double lr = 0, lg = 0, lb = 0; // accumulated light per channel (0..1+)
        if (useDefaultLight || lights.isEmpty()) {
            double[] c = lightContribution(lightX, lightY, lightZ, lightRange, 1.0,
                    0xFFFFFFFF, cx, cy, cz, nx, ny, nz);
            lr += c[0]; lg += c[1]; lb += c[2];
        } else {
            for (int i = 0; i < lights.size(); i++) {
                Light L = lights.get(i);
                double[] c = lightContribution(L.x, L.y, L.z, L.range, L.intensity,
                        L.rgb, cx, cy, cz, nx, ny, nz);
                lr += c[0]; lg += c[1]; lb += c[2];
            }
        }

        // Final brightness per channel = ambient + (1-ambient)*lightSum (clamped).
        double br = ambient + (1.0 - ambient) * lr; if (br > 1.0) br = 1.0;
        double bg = ambient + (1.0 - ambient) * lg; if (bg > 1.0) bg = 1.0;
        double bb = ambient + (1.0 - ambient) * lb; if (bb > 1.0) bb = 1.0;

        int r = clamp((int) (base.getRed()   * br));
        int g = clamp((int) (base.getGreen() * bg));
        int b = clamp((int) (base.getBlue()  * bb));
        p.fillRGB = (0xFF << 24) | (r << 16) | (g << 8) | b;
        return p;
    }

    // Scratch for lightContribution (avoids allocation per light per face).
    private final double[] lightOut = new double[3];

    /**
     * Colored Lambert term from a single light at (lx,ly,lz) onto a face with
     * centroid (cx,cy,cz) and normal (nx,ny,nz). Returns weighted {r,g,b}
     * contributions (each 0..intensity) in the reusable lightOut array.
     */
    private double[] lightContribution(double lx, double ly, double lz,
                                       double range, double intensity, int rgb,
                                       double cx, double cy, double cz,
                                       double nx, double ny, double nz) {
        lightOut[0] = lightOut[1] = lightOut[2] = 0;
        double dx = lx - cx, dy = ly - cy, dz = lz - cz;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1e-6) dist = 1e-6;
        if (range <= 0) range = 1e-6;
        double atten = 1.0 - dist / range;
        if (atten <= 0) return lightOut;                 // beyond this light
        double ndotl = (nx * dx + ny * dy + nz * dz) / dist;
        if (ndotl <= 0) return lightOut;                 // back-facing to light
        double f = ndotl * atten * intensity;
        lightOut[0] = f * (((rgb >> 16) & 0xFF) / 255.0);
        lightOut[1] = f * (((rgb >> 8) & 0xFF) / 255.0);
        lightOut[2] = f * ((rgb & 0xFF) / 255.0);
        return lightOut;
    }

    // --- Per-frame pass ---------------------------------------------------

    /**
     * Rasterize all supplied baked faces into the software framebuffer using a
     * per-pixel depth test, then blit the result onto {@code g2}. Because every
     * pixel keeps its nearest face, nearer geometry ALWAYS occludes farther
     * geometry (fixes the cross-object and coplanar overlap artifacts that the
     * painter's algorithm left behind). Faces that straddle the near plane are
     * clipped rather than culled, so nothing disappears at the frame edges.
     */
    public void drawPolygons(Graphics2D g2, List<Poly> polys) {
        ensureBuffer();
        updateCamera();

        // Clear color + depth.
        java.util.Arrays.fill(pixels, bgRGB);
        java.util.Arrays.fill(depth, Float.MAX_VALUE);

        for (int k = 0; k < polys.size(); k++) {
            rasterize(polys.get(k));
        }

        g2.drawImage(framebuffer, 0, 0, null);
    }

    private void rasterize(Poly p) {
        int n = p.n;

        // 1) Transform to camera space.
        int cam = 0;
        boolean allBehind = true;
        for (int i = 0; i < n; i++) {
            double dx = p.wx[i] - cEyeX;
            double dy = p.wy[i] - cEyeY;
            double dz = p.wz[i] - cEyeZ;
            double x1 = dx * cCosYaw + dz * cSinYaw;
            double z1 = -dx * cSinYaw + dz * cCosYaw;
            double y2 = dy * cCosPitch - z1 * cSinPitch;
            double z2 = dy * cSinPitch + z1 * cCosPitch;
            if (z2 >= NEAR_CLIP) allBehind = false;
            if (cam < 16) { camAx[cam] = x1; camAy[cam] = y2; camAz[cam] = z2; cam++; }
        }
        if (allBehind) return; // fully behind the eye

        // 2) Back-face cull (normal vs. view vector to centroid), before clipping.
        double ccx = 0, ccy = 0, ccz = 0;
        for (int i = 0; i < cam; i++) { ccx += camAx[i]; ccy += camAy[i]; ccz += camAz[i]; }
        ccx /= cam; ccy /= cam; ccz /= cam;
        double ncx = p.nx * cCosYaw + p.nz * cSinYaw;
        double nz1 = -p.nx * cSinYaw + p.nz * cCosYaw;
        double ncy = p.ny * cCosPitch - nz1 * cSinPitch;
        double ncz = p.ny * cSinPitch + nz1 * cCosPitch;
        if (ncx * ccx + ncy * ccy + ncz * ccz >= 0) return; // facing away

        // 3) Clip convex polygon against the near plane (z >= NEAR_CLIP).
        int m = clipNear(cam);
        if (m < 3) return;

        // 4) Perspective project clipped vertices to screen space.
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < m; i++) {
            double iz = 1.0 / camAz[i]; // camera depth
            sxs[i] = width / 2.0 + camAx[i] * iz * cScale;
            sys[i] = height / 2.0 - camAy[i] * iz * cScale;
            invzs[i] = iz;
            if (sxs[i] < minX) minX = sxs[i];
            if (sxs[i] > maxX) maxX = sxs[i];
            if (sys[i] < minY) minY = sys[i];
            if (sys[i] > maxY) maxY = sys[i];
        }

        // Trivially reject if the projected bbox misses the viewport.
        if (maxX < 0 || minX >= width || maxY < 0 || minY >= height) return;

        // 5) Plane of inverse-depth over screen space (perspective-correct 1/z).
        double e0x = sxs[0] - sxs[2], e0y = sys[0] - sys[2];
        double e1x = sxs[1] - sxs[2], e1y = sys[1] - sys[2];
        double det = e0x * e1y - e1x * e0y;
        if (Math.abs(det) < 1e-12) return;
        double i0 = invzs[0] - invzs[2];
        double i1 = invzs[1] - invzs[2];
        double A = (i0 * e1y - i1 * e0y) / det;
        double B = (e0x * i1 - e1x * i0) / det;
        double C = invzs[2] - A * sxs[2] - B * sys[2];

        rasterizeConvex(m, A, B, C, p.fillRGB);
    }

    /**
     * Sutherland-Hodgman clip of the camera-space polygon (in camAx/Y/Z, count
     * {@code cam}) against the near plane z >= NEAR_CLIP. Result is written back
     * into camAx/Y/Z and the new vertex count returned.
     */
    private int clipNear(int cam) {
        int out = 0;
        for (int i = 0; i < cam; i++) {
            int j = (i + 1) % cam;
            double ax = camAx[i], ay = camAy[i], az = camAz[i];
            double bx = camAx[j], by = camAy[j], bz = camAz[j];
            boolean ain = az >= NEAR_CLIP;
            boolean bin = bz >= NEAR_CLIP;
            if (ain) {
                camBx[out] = ax; camBy[out] = ay; camBz[out] = az; out++;
            }
            if (ain != bin) {
                double t = (NEAR_CLIP - az) / (bz - az);
                camBx[out] = ax + t * (bx - ax);
                camBy[out] = ay + t * (by - ay);
                camBz[out] = NEAR_CLIP;
                out++;
            }
            if (out >= 16) break;
        }
        System.arraycopy(camBx, 0, camAx, 0, out);
        System.arraycopy(camBy, 0, camAy, 0, out);
        System.arraycopy(camBz, 0, camAz, 0, out);
        return out;
    }

    /**
     * Scanline-fill a convex polygon (vertices in sxs/sys, count m) writing the
     * constant color where the interpolated depth beats the Z-buffer.
     */
    private void rasterizeConvex(int m, double A, double B, double C, int rgb) {
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < m; i++) {
            if (sys[i] < minY) minY = sys[i];
            if (sys[i] > maxY) maxY = sys[i];
        }
        int yStart = Math.max(0, (int) Math.floor(minY));
        int yEnd = Math.min(height - 1, (int) Math.ceil(maxY));

        for (int y = yStart; y <= yEnd; y++) {
            double py = y + 0.5;
            double xLeft = Double.MAX_VALUE, xRight = -Double.MAX_VALUE;
            for (int i = 0; i < m; i++) {
                int j = (i + 1) % m;
                double ay = sys[i], by = sys[j];
                if ((py >= Math.min(ay, by) && py < Math.max(ay, by))) {
                    double t = (py - ay) / (by - ay);
                    double ix = sxs[i] + t * (sxs[j] - sxs[i]);
                    if (ix < xLeft) xLeft = ix;
                    if (ix > xRight) xRight = ix;
                }
            }
            if (xLeft > xRight) continue;
            int xs = Math.max(0, (int) Math.ceil(xLeft - 0.5));
            int xe = Math.min(width - 1, (int) Math.floor(xRight - 0.5));
            int rowBase = y * width;
            for (int x = xs; x <= xe; x++) {
                double px = x + 0.5;
                double iz = A * px + B * py + C; // 1/z
                if (iz <= 0) continue;
                float z = (float) (1.0 / iz);
                int idx = rowBase + x;
                if (z < depth[idx]) {
                    depth[idx] = z;
                    pixels[idx] = rgb;
                }
            }
        }
    }

    private void ensureBuffer() {
        if (framebuffer == null) {
            framebuffer = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            pixels = ((java.awt.image.DataBufferInt) framebuffer.getRaster().getDataBuffer())
                    .getData();
            depth = new float[width * height];
        }
    }

    private void updateCamera() {
        double yaw = -player.getYaw();
        double pitch = -player.getPitch();
        cCosYaw = Math.cos(yaw); cSinYaw = Math.sin(yaw);
        cCosPitch = Math.cos(pitch); cSinPitch = Math.sin(pitch);
        cScale = (height / (2.0 * Math.tan(fov / 2.0))) * overscan;
        cEyeX = player.getX(); cEyeY = player.getY(); cEyeZ = player.getZ();
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

    /**
     * A single baked, light-shaded polygon: world vertices plus precomputed
     * outward normal, centroid, and shaded color. No per-frame scratch is
     * needed since rasterization reprojects from world space each pass.
     */
    public static final class Poly {
        final int n;
        final double[] wx, wy, wz;       // baked world vertices
        double nx, ny, nz;               // baked outward normal
        double cx, cy, cz;               // baked centroid
        int fillRGB;                      // baked shaded color

        Poly(int n) {
            this.n = n;
            wx = new double[n]; wy = new double[n]; wz = new double[n];
        }
    }

    /** A colored point light contributing to the baked shading. */
    public static final class Light {
        double x, y, z;      // world position
        double range;        // fade distance
        double intensity;    // brightness multiplier (typically ~1)
        int rgb;             // light color (0xFFRRGGBB)
    }
}
