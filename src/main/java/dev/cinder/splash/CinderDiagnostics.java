package dev.cinder.splash;

import java.util.Locale;

/**
 * Temporary stall diagnostics for the splash cinematic. Samples the render
 * thread if a frame takes unusually long so hitches can be traced to the code
 * that actually blocked, and breaks slow frames into tick/render/swap phases.
 */
public final class CinderDiagnostics {
    private static final long SAMPLE_INTERVAL_MS = 20L;
    private static final long STALL_THRESHOLD_MS = 50L;
    private static final long SLOW_PHASE_NANOS = 30_000_000L;

    private static volatile long lastSplashRenderHead;
    private static volatile long previousSplashRenderHead;
    private static volatile long lastDumpedGapStart;
    private static volatile boolean watchdogStarted;

    private static long renderStart;
    private static long tickStart;
    private static long gameStart;
    private static long swapStart;
    private static long tickNanos;
    private static long gameNanos;
    private static long swapNanos;

    private static boolean tracing;
    private static int traceFrames;
    private static long tracePreviousFrameHead;
    private static final StringBuilder trace = new StringBuilder();

    private CinderDiagnostics() {
    }

    public static void markSplashRenderStart(long nanos) {
        previousSplashRenderHead = lastSplashRenderHead;
        lastSplashRenderHead = nanos;
    }

    public static void startTrace() {
        tracing = true;
        traceFrames = 0;
        tracePreviousFrameHead = previousSplashRenderHead;
        trace.setLength(0);
        trace.append("Cinder early frame trace (frame, t, gap, total, tick, game, swap, other in ms):");
    }

    public static void startWatchdog() {
        if (watchdogStarted) {
            return;
        }
        watchdogStarted = true;
        Thread renderThread = Thread.currentThread();
        Thread watchdog = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(SAMPLE_INTERVAL_MS);
                } catch (InterruptedException e) {
                    return;
                }
                long start = lastSplashRenderHead;
                long elapsed = System.nanoTime() - start;
                if (start == 0L || !CinderCinematic.isActive()
                        || elapsed < STALL_THRESHOLD_MS * 1_000_000L
                        || lastDumpedGapStart == start) {
                    continue;
                }
                lastDumpedGapStart = start;
                StringBuilder stack = new StringBuilder();
                for (StackTraceElement element : renderThread.getStackTrace()) {
                    stack.append("\n    at ").append(element);
                }
                CinderSplashClient.LOGGER.info(String.format(Locale.ROOT,
                        "Cinder stall watchdog: %d ms since last splash render start (t=%.3fs); render thread:%s",
                        elapsed / 1_000_000L, CinderCinematic.time(), stack));
            }
        }, "Cinder Stall Watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    public static void renderHead() {
        renderStart = System.nanoTime();
        tickNanos = 0L;
        gameNanos = 0L;
        swapNanos = 0L;
    }

    public static void tickHead() {
        tickStart = System.nanoTime();
    }

    public static void tickTail() {
        long elapsed = System.nanoTime() - tickStart;
        tickNanos += elapsed;
        if (CinderCinematic.isActive() && elapsed >= SLOW_PHASE_NANOS) {
            CinderSplashClient.LOGGER.info(String.format(Locale.ROOT,
                    "Cinder slow MinecraftClient.tick %.1f ms at t=%.3fs",
                    elapsed / 1.0e6, CinderCinematic.time()));
        }
    }

    public static void gameHead() {
        gameStart = System.nanoTime();
    }

    public static void gameTail() {
        long elapsed = System.nanoTime() - gameStart;
        gameNanos += elapsed;
        if (CinderCinematic.isActive() && elapsed >= SLOW_PHASE_NANOS) {
            CinderSplashClient.LOGGER.info(String.format(Locale.ROOT,
                    "Cinder slow GameRenderer.render %.1f ms at t=%.3fs",
                    elapsed / 1.0e6, CinderCinematic.time()));
        }
    }

    public static void swapHead() {
        swapStart = System.nanoTime();
    }

    public static void swapTail() {
        long elapsed = System.nanoTime() - swapStart;
        swapNanos += elapsed;
        if (CinderCinematic.isActive() && elapsed >= SLOW_PHASE_NANOS) {
            CinderSplashClient.LOGGER.info(String.format(Locale.ROOT,
                    "Cinder slow Window.swapBuffers %.1f ms at t=%.3fs",
                    elapsed / 1.0e6, CinderCinematic.time()));
        }
    }

    public static void renderTail() {
        if (!CinderCinematic.isActive()) {
            return;
        }
        long now = System.nanoTime();
        long total = now - renderStart;
        if (total >= SLOW_PHASE_NANOS) {
            long other = total - tickNanos - gameNanos - swapNanos;
            CinderSplashClient.LOGGER.info(String.format(Locale.ROOT,
                    "Cinder slow frame %.1f ms (ticks %.1f, gameRenderer %.1f, swap %.1f, other %.1f) at t=%.3fs",
                    total / 1.0e6, tickNanos / 1.0e6, gameNanos / 1.0e6,
                    swapNanos / 1.0e6, other / 1.0e6, CinderCinematic.time()));
        }
        if (tracing) {
            long frameHead = lastSplashRenderHead;
            long gap = tracePreviousFrameHead == 0L ? 0L : frameHead - tracePreviousFrameHead;
            tracePreviousFrameHead = frameHead;
            long other = total - tickNanos - gameNanos - swapNanos;
            trace.append(String.format(Locale.ROOT,
                    "\n  f=%d t=%.3f gap=%.1f total=%.1f tick=%.1f game=%.1f swap=%.1f other=%.1f",
                    traceFrames, CinderCinematic.time(), gap / 1.0e6, total / 1.0e6,
                    tickNanos / 1.0e6, gameNanos / 1.0e6, swapNanos / 1.0e6, other / 1.0e6));
            traceFrames++;
            if (CinderCinematic.time() >= 1.0f || traceFrames >= 90) {
                tracing = false;
                CinderSplashClient.LOGGER.info(trace.toString());
            }
        }
    }
}
