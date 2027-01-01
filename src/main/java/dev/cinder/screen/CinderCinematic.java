package dev.cinder.screen;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.MusicTracker;
import net.minecraft.client.sound.MusicType;

/**
 * Timeline and session state for the Cinder screen cinematic.
 *
 * 0.00 - 0.55  vanilla red loading screen fades to black (Mojang logo held)
 * 0.55 - 0.85  black hold with the Mojang wordmark
 * 0.85 - 2.55  Mojang wordmark burns away left to right, revealing CINDER
 * 2.55 - 3.10  CINDER holds with a warm ember rim
 * 3.10 - 4.65  the whole splash burns away bottom to top, revealing the menu
 * 4.65 - 5.50  live menu; ember tail settles (overlay is gone, input unlocked)
 */
public final class CinderCinematic {
    public static final float T_RED_END = 0.55f;
    public static final float T_LOGO_START = 0.85f;
    public static final float T_LOGO_END = 2.55f;
    public static final float T_HOLD_END = 3.10f;
    public static final float T_FULL_START = 3.10f;
    public static final float T_FULL_END = 4.65f;
    public static final float T_TAIL_END = 5.50f;
    public static final float T_TAIL_FADE_START = 4.75f;
    /** Start vanilla menu music as the splash cue begins its fade-out. */
    public static final float T_MENU_MUSIC = 4.45f;

    private static boolean overlayActive;
    private static boolean tailActive;
    private static boolean startedOnce;
    private static boolean rendererFailed;
    private static float time;
    private static long lastNanos;
    private static boolean sTheme;
    private static boolean sMenuMusic;

    private CinderCinematic() {
    }

    /** True if a cinematic may begin for the title screen that is about to appear. */
    public static boolean canStart() {
        return !startedOnce && !rendererFailed;
    }

    /** Overlay phase: cinematic owns the screen and input is locked. */
    public static boolean isActive() {
        return overlayActive;
    }

    /** Ember tail phase after the overlay has been removed. */
    public static boolean isTailActive() {
        return tailActive;
    }

    public static boolean isBusy() {
        return overlayActive || tailActive;
    }

    public static boolean hasTailFinished() {
        return startedOnce && !rendererFailed && !overlayActive && !tailActive;
    }

    public static void start() {
        startedOnce = true;
        overlayActive = true;
        tailActive = false;
        time = 0.0f;
        lastNanos = System.nanoTime();
        sTheme = false;
        sMenuMusic = false;
        CinderDiagnostics.startTrace();
    }

    /**
     * Advances the timeline by real elapsed time, clamped per frame so a hitch
     * stalls the sequence briefly instead of skipping part of it.
     */
    public static float advance() {
        long now = System.nanoTime();
        float dt = (now - lastNanos) * 1.0e-9f;
        lastNanos = now;
        if (dt < 0.0f) {
            dt = 0.0f;
        } else if (dt > 0.1f) {
            dt = 0.1f;
        }
        time += dt;
        return time;
    }

    public static float time() {
        return time;
    }

    public static float tailFade() {
        float x = (time - T_TAIL_FADE_START) / (T_TAIL_END - T_TAIL_FADE_START);
        x = Math.max(0.0f, Math.min(1.0f, x));
        return 1.0f - x * x * (3.0f - 2.0f * x);
    }

    public static void updateSounds() {
        if (!sTheme) {
            sTheme = true;
            CinderSounds.play(CinderSounds.CINDER_THEME, 0.82f, 1.0f);
        }
        if (!sMenuMusic && time >= T_MENU_MUSIC) {
            sMenuMusic = true;
            MusicTracker tracker = MinecraftClient.getInstance().getMusicTracker();
            if (!tracker.isPlayingType(MusicType.MENU)) {
                tracker.play(MusicType.MENU);
            }
        }
    }

    /** Overlay removed at 4.65s; tail particles keep drawing from GameRenderer. */
    public static void enterTail() {
        overlayActive = false;
        tailActive = true;
    }

    public static void finish() {
        overlayActive = false;
        tailActive = false;
    }

    public static void abort() {
        overlayActive = false;
        tailActive = false;
    }

    /** Permanently disables the cinematic for this session after a renderer error. */
    public static void markRendererFailed() {
        rendererFailed = true;
        overlayActive = false;
        tailActive = false;
    }
}
