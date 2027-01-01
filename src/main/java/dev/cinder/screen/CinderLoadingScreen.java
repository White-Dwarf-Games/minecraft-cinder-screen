package dev.cinder.screen;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

/**
 * Cinder loading screen for opening a singleplayer world or joining a server.
 *
 * Layout is authored on a 1280x720 logical canvas and uniformly scaled by the
 * current GUI height, so the relative placement matches the mockup at any
 * resolution and aspect ratio. The scene, wordmark, hint and loading bar are
 * all drawn through Minecraft's own 2D DrawContext.
 */
public final class CinderLoadingScreen {
    private static final Identifier WORLD_TEX = new Identifier(CinderScreenClient.MOD_ID, "textures/gui/cinder/loading_world.png");
    private static final Identifier WORDMARK_TEX = new Identifier(CinderScreenClient.MOD_ID, "textures/gui/cinder/loading_wordmark.png");
    private static final String WORLD_PATH = "textures/gui/cinder/loading_world.png";
    private static final String WORDMARK_PATH = "textures/gui/cinder/loading_wordmark.png";

    // Must match tools/bake_loading_assets.py.
    private static final int WORDMARK_INK_HEIGHT = 160;
    private static final int WORDMARK_PAD = 56;

    // Layout constants in 1280x720 logical pixels (see tools/mockup_loading.py).
    private static final float LOGICAL_H = 720.0f;
    private static final float MARGIN = 44.0f;
    private static final float WORDMARK_LOGICAL_INK_H = 40.0f;
    private static final float TEXT_SCALE = 2.0f;
    private static final float HINT_CENTER_Y = 0.60f * LOGICAL_H;
    private static final float HINT_LINE_SPACING = 26.0f;
    private static final float BAR_W = 330.0f;
    private static final float BAR_H = 10.0f;
    private static final float MESSAGE_GAP = 24.0f;

    private static final int HINT_COLOR = 0xF8F2E8;
    private static final int MESSAGE_COLOR = 0xFAF6F0;
    private static final int BAR_DEEP = 0xD64A16;
    private static final int BAR_BRIGHT = 0xFFBE68;

    private static final float FADE_IN_SECONDS = 0.45f;
    private static final float FADE_OUT_SECONDS = 0.45f;
    private static final float REVEAL_SECONDS = 0.35f;

    private enum Phase { IDLE, ACTIVE, FADING_OUT, REVEAL }

    private static Phase phase = Phase.IDLE;
    private static boolean failed;
    private static long animationStartNanos;
    private static long loadStartNanos;
    private static long fadeOutStartNanos;
    private static long revealStartNanos;
    private static int worldTexW;
    private static int worldTexH;
    private static int wordmarkTexW;
    private static int wordmarkTexH;
    private static final Map<String, Background> BACKGROUND_CACHE = new HashMap<>();
    private static final Random RANDOM = new Random();
    private static String currentTip;
    private static String previousTip;
    private static String currentBackground;
    private static String previousBackground;
    private static long nextRotationNanos;
    private static long selectionFadeStartNanos;
    private static final float CHANGE_FADE_SECONDS = 0.8f;

    private record Background(Identifier id, int width, int height) { }

    private record SelectionTransition(boolean showPrevious, float blackAlpha) {
        private static final SelectionTransition NONE = new SelectionTransition(false, 0f);
    }

    private CinderLoadingScreen() {
    }

    public static boolean isEnabled() {
        CinderConfig config = CinderConfig.get();
        return config.loadingEnabled && !failed;
    }

    public static boolean isLoadActive() {
        return phase == Phase.ACTIVE || phase == Phase.FADING_OUT;
    }

    /** Marks the start of a loading sequence; keeps the animation continuous across screens. */
    public static void markLoadActive() {
        if (phase == Phase.ACTIVE) {
            return;
        }
        long now = System.nanoTime();
        boolean fresh = phase == Phase.IDLE || phase == Phase.REVEAL;
        phase = Phase.ACTIVE;
        loadStartNanos = now;
        fadeOutStartNanos = 0L;
        revealStartNanos = 0L;
        if (fresh || animationStartNanos == 0L) {
            animationStartNanos = now;
            CinderConfig config = CinderConfig.get();
            currentTip = randomChoice(config.loadingTips, null);
            currentBackground = randomChoice(config.loadingBackgrounds, null);
            previousTip = null;
            previousBackground = null;
            nextRotationNanos = now + config.rotationSeconds * 1_000_000_000L;
            selectionFadeStartNanos = 0L;
        }
    }

    public static void beginWorldJoin() {
        markLoadActive();
    }

    public static void endLoading() {
        phase = Phase.IDLE;
        fadeOutStartNanos = 0L;
        revealStartNanos = 0L;
    }

    /** Starts the fade-out to black once the final loading screen is done. */
    public static void beginFadeOut() {
        if (phase == Phase.FADING_OUT) {
            return;
        }
        if (phase == Phase.IDLE) {
            markLoadActive();
        }
        phase = Phase.FADING_OUT;
        fadeOutStartNanos = System.nanoTime();
    }

    public static boolean isFadeOutComplete() {
        if (phase != Phase.FADING_OUT) {
            return false;
        }
        return (System.nanoTime() - fadeOutStartNanos) / 1.0e9f >= FADE_OUT_SECONDS;
    }

    /** Called after the loading screen has closed at full black; fades the world in. */
    public static void finishFadeOut() {
        phase = Phase.REVEAL;
        fadeOutStartNanos = 0L;
        revealStartNanos = System.nanoTime();
    }

    /**
     * Draws the final black-to-game reveal on top of the game after the loading
     * screen has closed. Called from GameRenderer's tail hook.
     */
    public static void renderGlobalReveal(MinecraftClient client) {
        if (phase != Phase.REVEAL) {
            return;
        }
        float elapsed = (System.nanoTime() - revealStartNanos) / 1.0e9f;
        float progress = elapsed / REVEAL_SECONDS;
        if (progress >= 1.0f) {
            phase = Phase.IDLE;
            revealStartNanos = 0L;
            return;
        }
        float black = 1.0f - smoothstep(progress);
        int alpha = Math.round(MathHelper.clamp(black, 0.0f, 1.0f) * 255.0f);
        if (alpha <= 0) {
            return;
        }
        try {
            DrawContext context = new DrawContext(client, client.getBufferBuilders().getEntityVertexConsumers());
            context.fill(0, 0, context.getScaledWindowWidth(), context.getScaledWindowHeight(), alpha << 24);
            context.draw();
        } catch (Throwable t) {
            phase = Phase.IDLE;
            CinderScreenClient.LOGGER.error("Cinder loading reveal failed", t);
        }
    }

    private static float smoothstep(float t) {
        float x = MathHelper.clamp(t, 0.0f, 1.0f);
        return x * x * (3.0f - 2.0f * x);
    }

    /** Smooth filling bar used while vanilla exposes no numeric progress. */
    public static float animatedProgress() {
        if (animationStartNanos == 0L) {
            animationStartNanos = System.nanoTime();
        }
        float t = (System.nanoTime() - animationStartNanos) / 1.0e9f;
        float value = 0.12f + 0.74f * (1.0f - (float) Math.exp(-t * 0.85f));
        return MathHelper.clamp(value, 0.0f, 0.95f);
    }

    /**
     * Renders the Cinder loading screen. Returns true when the frame was drawn
     * and the caller should cancel the vanilla screen render. On failure the
     * vanilla screen is left untouched for the rest of the session.
     */
    public static boolean renderSafe(DrawContext context, Text message, float progress) {
        if (!isEnabled()) {
            return false;
        }
        try {
            render(context, message, progress);
            return true;
        } catch (Throwable t) {
            failed = true;
            phase = Phase.IDLE;
            CinderScreenClient.LOGGER.error("Cinder loading screen failed; falling back to vanilla loading screens", t);
            return false;
        }
    }

    private static void render(DrawContext context, Text message, float progress) {
        MinecraftClient client = MinecraftClient.getInstance();
        ensureTextures(client);

        int screenW = context.getScaledWindowWidth();
        int screenH = context.getScaledWindowHeight();
        if (screenW <= 0 || screenH <= 0) {
            return;
        }
        TextRenderer textRenderer = client.textRenderer;

        updateRotatingSelections();
        SelectionTransition transition = selectionTransition();
        String displayedBackground = transition.showPrevious() ? previousBackground : currentBackground;
        String displayedTip = transition.showPrevious() ? previousTip : currentTip;
        Background activeBackground = getBackground(client, displayedBackground);
        drawCover(context, activeBackground, screenW, screenH);

        float scale = screenH / LOGICAL_H;
        float logicalW = screenW / scale;
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.scale(scale, scale, 1.0f);

        // Bottom-right loading message stays part of the scene and fades with it.
        float barX = logicalW - MARGIN - BAR_W;
        float barY = LOGICAL_H - MARGIN - BAR_H;
        drawText(context, textRenderer, message, barX + BAR_W, barY - MESSAGE_GAP, true, MESSAGE_COLOR);

        // Rotation-only black fade: covers the background and loading
        // message, but not the progress bar or wordmark drawn afterwards.
        if (transition.blackAlpha() > 0.001f) {
            context.draw();
            drawSelectionFade(context, logicalW, transition.blackAlpha());
            context.draw();
        }

        // Apply the same black fade directly to the glyphs, independent of GUI depth.
        drawTip(context, textRenderer, displayedTip, 1f - transition.blackAlpha());

        // Progress bar and wordmark stay on top of the rotation fade.
        drawLoadingBar(context, barX, barY, progress);
        drawWordmark(context);

        matrices.pop();

        // Black fade overlay: reveals the loading screen on entry, covers it on exit.
        long now = System.nanoTime();
        float fadeIn = 1.0f - smoothstep((now - loadStartNanos) / 1.0e9f / FADE_IN_SECONDS);
        float fadeOut = 0.0f;
        if (phase == Phase.FADING_OUT) {
            fadeOut = smoothstep((now - fadeOutStartNanos) / 1.0e9f / FADE_OUT_SECONDS);
        }
        float black = Math.max(fadeIn, fadeOut);
        if (black > 0.002f) {
            int alpha = Math.round(MathHelper.clamp(black, 0.0f, 1.0f) * 255.0f);
            // Finish buffered glyphs (including their shadows) before the final overlay.
            context.draw();
            context.fill(0, 0, screenW, screenH, 500, alpha << 24);
            context.draw();
        }
    }

    private static void drawCover(DrawContext context, Background background, int screenW, int screenH) {
        float texAspect = (float) background.width / background.height;
        float screenAspect = (float) screenW / screenH;
        int srcX = 0;
        int srcY = 0;
        int srcW = background.width;
        int srcH = background.height;
        if (screenAspect > texAspect) {
            srcH = Math.max(1, Math.round(background.width / screenAspect));
            srcY = (background.height - srcH) / 2;
        } else {
            srcW = Math.max(1, Math.round(background.height * screenAspect));
            srcX = (background.width - srcW) / 2;
        }
        context.drawTexture(background.id, 0, 0, screenW, screenH,
                (float) srcX, (float) srcY, srcW, srcH, background.width, background.height);
    }

    private static void drawSelectionFade(DrawContext context, float logicalW, float alpha) {
        int fillAlpha = Math.round(MathHelper.clamp(alpha, 0f, 1f) * 255f);
        if (fillAlpha <= 0) return;
        context.fill(0, 0, (int) Math.ceil(logicalW), (int) Math.ceil(LOGICAL_H), fillAlpha << 24);
    }

    private static void drawTip(DrawContext context, TextRenderer renderer, String tip, float brightness) {
        if (tip == null || brightness <= 0f) return;
        String[] lines = tip.split("\n", -1);
        float lineSpacing = HINT_LINE_SPACING;
        float blockH = lines.length * lineSpacing - 6f;
        float top = HINT_CENTER_Y - blockH / 2f;
        int color = lerpColor(0, HINT_COLOR, brightness);
        for (int i = 0; i < lines.length; i++) {
            drawText(context, renderer, Text.literal(lines[i]), MARGIN, top + i * lineSpacing, false, color);
        }
    }

    private static void updateRotatingSelections() {
        CinderConfig config = CinderConfig.get();
        if (currentTip == null) currentTip = randomChoice(config.loadingTips, null);
        if (currentBackground == null) currentBackground = randomChoice(config.loadingBackgrounds, null);
        long now = System.nanoTime();
        if (now < nextRotationNanos) return;
        previousTip = currentTip;
        previousBackground = currentBackground;
        currentTip = randomChoice(config.loadingTips, previousTip);
        currentBackground = randomChoice(config.loadingBackgrounds, previousBackground);
        selectionFadeStartNanos = now;
        nextRotationNanos = now + config.rotationSeconds * 1_000_000_000L;
    }

    private static SelectionTransition selectionTransition() {
        if (selectionFadeStartNanos == 0L) {
            return SelectionTransition.NONE;
        }
        long elapsed = System.nanoTime() - selectionFadeStartNanos;
        long total = (long) (CHANGE_FADE_SECONDS * 1_000_000_000.0);
        if (elapsed >= total) {
            previousTip = null;
            previousBackground = null;
            selectionFadeStartNanos = 0L;
            return SelectionTransition.NONE;
        }
        long half = total / 2;
        if (elapsed < half) {
            float alpha = smoothstep((float) elapsed / half);
            return new SelectionTransition(true, alpha);
        }
        float alpha = 1f - smoothstep((float) (elapsed - half) / (total - half));
        return new SelectionTransition(false, alpha);
    }

    private static String randomChoice(java.util.List<String> values, String avoid) {
        if (values.isEmpty()) return "";
        if (values.size() == 1) return values.get(0);
        int index = RANDOM.nextInt(values.size());
        if (values.get(index).equals(avoid)) {
            index = (index + 1 + RANDOM.nextInt(values.size() - 1)) % values.size();
        }
        return values.get(index);
    }

    private static Background getBackground(MinecraftClient client, String name) {
        String key = name == null || name.isBlank() ? "world_01.jpg" : name.trim();
        Background cached = BACKGROUND_CACHE.get(key);
        if (cached != null) return cached;
        try {
            NativeImage image = null;
            Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                    .resolve("cinder_screen").resolve("backgrounds").normalize();
            Path file = dir.resolve(key).normalize();
            if (file.startsWith(dir) && Files.isRegularFile(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    image = NativeImage.read(in);
                }
            }
            if (image == null) {
                try (InputStream in = CinderSounds.openAsset("loading/backgrounds/" + key)) {
                    image = NativeImage.read(in);
                }
            }
            if (image == null) {
                throw new IOException("Could not decode " + key);
            }
            Identifier id = new Identifier(CinderScreenClient.MOD_ID,
                    "dynamic/loading_background_" + Integer.toUnsignedString(key.hashCode()));
            int width = image.getWidth();
            int height = image.getHeight();
            client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(image));
            Background result = new Background(id, width, height);
            BACKGROUND_CACHE.put(key, result);
            return result;
        } catch (IOException | RuntimeException e) {
            CinderScreenClient.LOGGER.warn("Could not load configured loading background '{}'; using bundled default", key, e);
            Background fallback = new Background(WORLD_TEX, worldTexW, worldTexH);
            BACKGROUND_CACHE.put(key, fallback);
            return fallback;
        }
    }

    /** Draws a vanilla-font text line at logical (1280x720) coordinates. */
    private static void drawText(DrawContext context, TextRenderer textRenderer, Text text,
                                 float logicalX, float logicalTopY, boolean alignRight, int color) {
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.scale(TEXT_SCALE, TEXT_SCALE, 1.0f);
        int x = Math.round(logicalX / TEXT_SCALE);
        int y = Math.round(logicalTopY / TEXT_SCALE);
        if (alignRight) {
            x -= textRenderer.getWidth(text);
        }
        context.drawText(textRenderer, text, x, y, color, true);
        matrices.pop();
    }

    private static void drawLoadingBar(DrawContext context, float barX, float barY, float progress) {
        int x0 = Math.round(barX);
        int y0 = Math.round(barY);
        int x1 = x0 + Math.round(BAR_W);
        int y1 = y0 + Math.round(BAR_H);

        // soft shadow + rounded dark track
        context.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, 0x33000000);
        context.fill(x0 + 1, y0, x1 - 1, y1, 0xB90A0706);
        context.fill(x0, y0 + 1, x1, y1 - 1, 0xB90A0706);
        context.fill(x0, y0, x1, y0 + 1, 0x22FFFFFF);

        float clamped = MathHelper.clamp(progress, 0.0f, 1.0f);
        int innerW = x1 - x0 - 4;
        int fillW = (int) Math.floor(innerW * clamped);
        if (fillW > 0) {
            int fx = x0 + 2;
            int fy = y0 + 2;
            int fh = Math.max(1, y1 - y0 - 4);

            // ember glow behind the fill
            context.fill(fx - 2, y0, fx + fillW + 2, y1, 0x26FF8A2E);

            int segments = Math.max(1, Math.min(40, fillW));
            for (int i = 0; i < segments; i++) {
                int sx0 = fx + fillW * i / segments;
                int sx1 = (i == segments - 1) ? fx + fillW : fx + fillW * (i + 1) / segments;
                float t = (i + 0.5f) / segments;
                context.fill(sx0, fy, sx1, fy + fh, lerpColor(BAR_DEEP, BAR_BRIGHT, t));
            }

            // bright leading edge
            int tipW = Math.min(4, fillW);
            context.fill(fx + fillW - tipW, fy + 1, fx + fillW, fy + fh - 1, 0xE6FFBE68);
        }
    }

    private static void drawWordmark(DrawContext context) {
        float inkScale = WORDMARK_LOGICAL_INK_H / WORDMARK_INK_HEIGHT;
        int drawW = Math.max(1, Math.round(wordmarkTexW * inkScale));
        int drawH = Math.max(1, Math.round(wordmarkTexH * inkScale));
        int pad = Math.round(WORDMARK_PAD * inkScale);
        int x = Math.round(MARGIN) - pad;
        int y = Math.round(LOGICAL_H - MARGIN - WORDMARK_LOGICAL_INK_H) - pad;
        float seconds = (System.nanoTime() - animationStartNanos) * 1e-9f;
        float pulse = 0.5f + 0.5f * (float)Math.sin(seconds * 3.2f);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        context.setShaderColor(1f, 0.58f, 0.26f, 0.18f + 0.19f * pulse);
        try {
            for (int i = 0; i < 4; i++) {
                int dx = i == 0 ? -2 : i == 1 ? 2 : 0;
                int dy = i == 2 ? -2 : i == 3 ? 2 : 0;
                context.drawTexture(WORDMARK_TEX, x + dx, y + dy, drawW, drawH,
                        0f, 0f, wordmarkTexW, wordmarkTexH, wordmarkTexW, wordmarkTexH);
            }
        } finally {
            context.setShaderColor(1f, 1f, 1f, 1f);
        }
        // Shade contiguous strips of the original ink so the glint follows the letters.
        float shineRadius = 42f;
        float sweepDuration = 2.4f;
        float sweep = (seconds % sweepDuration) / sweepDuration;
        float center = drawW + shineRadius - sweep * (drawW + 2f * shineRadius);
        try {
            for (int left = 0; left < drawW; left += 6) {
                int right = Math.min(left + 6, drawW);
                float distance = Math.abs((left + right) * 0.5f - center) / shineRadius;
                float edge = 1f - smoothstep(distance);
                // Soft ember-colored highlight, matched to the progress-bar gradient.
                float shine = edge * edge * (0.72f + 0.28f * edge);
                float strength = 0.62f * shine;
                context.setShaderColor(1.0f, 1.0f - 0.48f * strength,
                        1.0f - 0.78f * strength, 1f);
                int u = Math.round((float) left * wordmarkTexW / drawW);
                int endU = Math.round((float) right * wordmarkTexW / drawW);
                context.drawTexture(WORDMARK_TEX, x + left, y, right - left, drawH,
                        (float) u, 0f, endU - u, wordmarkTexH, wordmarkTexW, wordmarkTexH);
            }
        } finally {
            context.setShaderColor(1f, 1f, 1f, 1f);
        }
        // Short staggered ember pops along the letter tops, timed independently of FPS.
        for (int i = 0; i < 7; i++) {
            float cycle = seconds * (0.85f + i * 0.07f) + i * 0.618f;
            float age = cycle - (float)Math.floor(cycle);
            if (age > 0.55f) continue;
            float life = age / 0.55f;
            int sx = x + pad + 6 + i * (drawW - 2 * pad - 12) / 6
                    + Math.round(3 * (float)Math.sin(cycle * 4 + i));
            int sy = y + pad + 4 - Math.round(13 * life);
            int alpha = Math.round(205 * (1 - life));
            context.fill(sx, sy, sx + 2, sy + 2, alpha << 24 | 0xFFD392);
        }
    }

    private static int lerpColor(int fromRgb, int toRgb, float t) {
        int r = Math.round(((fromRgb >> 16) & 0xFF) * (1.0f - t) + ((toRgb >> 16) & 0xFF) * t);
        int g = Math.round(((fromRgb >> 8) & 0xFF) * (1.0f - t) + ((toRgb >> 8) & 0xFF) * t);
        int b = Math.round((fromRgb & 0xFF) * (1.0f - t) + (toRgb & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ----------------------------------------------------------------- textures

    private static void ensureTextures(MinecraftClient client) {
        TextureManager textureManager = client.getTextureManager();
        AbstractTexture world = textureManager.getOrDefault(WORLD_TEX, null);
        if (world == null) {
            NativeImage image = readImage(WORLD_PATH);
            worldTexW = image.getWidth();
            worldTexH = image.getHeight();
            textureManager.registerTexture(WORLD_TEX, new NativeImageBackedTexture(image));
        }
        AbstractTexture wordmark = textureManager.getOrDefault(WORDMARK_TEX, null);
        if (wordmark == null) {
            NativeImage image = readImage(WORDMARK_PATH);
            wordmarkTexW = image.getWidth();
            wordmarkTexH = image.getHeight();
            textureManager.registerTexture(WORDMARK_TEX, new NativeImageBackedTexture(image));
        }
    }

    private static NativeImage readImage(String path) {
        try (InputStream in = CinderSounds.openAsset(path)) {
            NativeImage image = NativeImage.read(in);
            if (image == null) {
                throw new IOException("Could not decode " + path);
            }
            return image;
        } catch (IOException e) {
            throw new RuntimeException("Could not load Cinder loading texture " + path, e);
        }
    }
}
