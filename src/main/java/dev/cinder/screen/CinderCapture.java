package dev.cinder.screen;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Locale;
import javax.imageio.ImageIO;

import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Development-only frame capture. Enabled with -Dcinder.capture=<dir>; writes
 * one PNG per scheduled timestamp and (with -Dcinder.capture.exit=true) closes
 * the client after the last one. Never active in normal play.
 */
public final class CinderCapture {
    private static final String DIR = System.getProperty("cinder.capture", "").trim();
    private static final boolean EXIT = Boolean.parseBoolean(System.getProperty("cinder.capture.exit", "false"));
    private static final float[] TARGETS = {
            0.05f, 0.30f, 0.60f, 0.90f, 1.30f, 1.70f, 2.10f, 2.45f, 2.70f,
            3.00f, 3.30f, 3.70f, 4.10f, 4.45f, 4.62f, 4.72f, 4.95f, 5.25f, 5.45f, 5.80f
    };
    private static int index;
    private static boolean done;

    private CinderCapture() {
    }

    public static boolean isEnabled() {
        return !DIR.isEmpty();
    }

    public static void afterOverlayFrame(MinecraftClient client, float time) {
        if (!isEnabled() || done || index >= TARGETS.length) {
            return;
        }
        if (time >= TARGETS[index]) {
            capture(client, time, "overlay");
        }
    }

    public static void afterTailFrame(MinecraftClient client, float time) {
        if (!isEnabled() || done || index >= TARGETS.length) {
            return;
        }
        if (time >= TARGETS[index]) {
            capture(client, time, "tail");
        }
    }

    /**
     * Dev diagnostic: grabs the bare title screen (before the cinematic's
     * composite) for the full-burn timestamps.
     */
    private static float lastMenuTime = -10f;

    public static void afterMenuFrame(MinecraftClient client, float time) {
        if (!isEnabled() || done || index >= TARGETS.length) {
            return;
        }
        float target = TARGETS[index];
        if (target >= 3.5f && target <= 4.6f && time >= target && time - lastMenuTime > 0.25f) {
            lastMenuTime = time;
            captureRaw(client, time, "menu");
        }
    }

    private static int idleFrames;

    /** Called from the GameRenderer tail hook on every frame after the tail ended. */
    public static void onIdleFrame(MinecraftClient client) {
        if (!isEnabled() || done || index >= TARGETS.length) {
            return;
        }
        if (!CinderConfig.get().splashEnabled) {
            // Vanilla control run: wait a couple of seconds and grab the title screen.
            if (++idleFrames == 90 && client.currentScreen != null
                    && client.currentScreen.getClass().getSimpleName().equals("TitleScreen")) {
                index = TARGETS.length - 1;
                capture(client, 0f, "vanilla");
            }
            return;
        }
        if (!CinderCinematic.hasTailFinished()) {
            return;
        }
        if (TARGETS[index] >= CinderCinematic.T_TAIL_END - 0.01f) {
            capture(client, CinderCinematic.time(), "idle");
        }
    }

    private static void capture(MinecraftClient client, float time, String tag) {
        capture(client, time, tag, false);
    }

    /** Writes a frame without consuming a schedule slot. */
    private static void captureRaw(MinecraftClient client, float time, String tag) {
        capture(client, time, tag, true);
    }

    private static void capture(MinecraftClient client, float time, String tag, boolean keepIndex) {
        int savedIndex = index;
        int width = client.getFramebuffer().textureWidth;
        int height = client.getFramebuffer().textureHeight;
        if (width <= 0 || height <= 0) {
            return;
        }
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, client.getFramebuffer().fbo);
        ByteBuffer buf = ByteBuffer.allocateDirect(width * height * 4);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            int src = (height - 1 - y) * width * 4;
            for (int x = 0; x < width; x++) {
                int i = src + x * 4;
                int r = buf.get(i) & 0xFF;
                int g = buf.get(i + 1) & 0xFF;
                int b = buf.get(i + 2) & 0xFF;
                row[x] = (r << 16) | (g << 8) | b;
            }
            img.setRGB(0, y, width, 1, row, 0, width);
        }
        File out = new File(DIR, String.format(Locale.ROOT, "frame_%05.2f_%s.png", time, tag));
        try {
            File parent = out.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            ImageIO.write(img, "png", out);
            CinderScreenClient.LOGGER.info("Captured {}", out.getName());
        } catch (IOException e) {
            CinderScreenClient.LOGGER.warn("Failed to write capture {}", out, e);
        }
        if (keepIndex) {
            index = savedIndex;
            return;
        }
        index++;
        if (index >= TARGETS.length) {
            done = true;
            if (EXIT) {
                CinderScreenClient.LOGGER.info("Capture schedule complete, stopping client");
                client.scheduleStop();
            }
        }
    }
}
