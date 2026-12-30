package dev.cinder.splash;

import java.lang.reflect.Field;

/**
 * Holds the splash handoff frame until deferred title-screen work from other
 * mods has finished. Punchy parses its animation library again on a delayed
 * client tick shortly after the title screen appears; starting the cinematic
 * immediately lets that ~300 ms parse land in the middle of the red fade.
 */
public final class CinderStartupGate {
    private static final long SLOW_TICK_NANOS = 25_000_000L;
    private static final long QUIET_AFTER_SLOW_TICK_NANOS = 100_000_000L;

    private static boolean punchyResolved;
    private static Field punchySettleTicksField;
    private static boolean punchySettledPassPending;
    private static boolean deferredWorkSettled = true;
    private static long tickStartNanos;
    private static long lastSlowTickNanos;

    private CinderStartupGate() {
    }

    /** Called once when the title screen has finished its resource reload. */
    public static void beginTitleScreen() {
        punchySettledPassPending = false;
        deferredWorkSettled = true;
        Field field = resolvePunchySettleTicksField();
        if (field != null) {
            try {
                int remainingTicks = field.getInt(null);
                if (remainingTicks > 0) {
                    punchySettledPassPending = true;
                    deferredWorkSettled = false;
                    CinderSplashClient.LOGGER.info(
                            "Cinder holding handoff frame for Punchy deferred reload ({} ticks remaining)",
                            remainingTicks);
                }
            } catch (Throwable ignored) {
                // Fail open: if the mod's internals differ, just start normally.
            }
        }
    }

    public static void onClientTickStart() {
        tickStartNanos = System.nanoTime();
    }

    public static void onClientTickEnd() {
        long now = System.nanoTime();
        if (now - tickStartNanos >= SLOW_TICK_NANOS) {
            lastSlowTickNanos = now;
        }
        if (!punchySettledPassPending) {
            return;
        }
        Field field = resolvePunchySettleTicksField();
        if (field == null) {
            punchySettledPassPending = false;
            deferredWorkSettled = true;
            return;
        }
        try {
            if (field.getInt(null) <= 0) {
                // MinecraftClient.tick() runs Fabric's END_CLIENT_TICK callbacks
                // before returning, so the settled pass has finished by now.
                punchySettledPassPending = false;
                deferredWorkSettled = true;
                CinderSplashClient.LOGGER.info("Cinder deferred reload settled; ready to start cinematic");
            }
        } catch (Throwable ignored) {
            punchySettledPassPending = false;
            deferredWorkSettled = true;
        }
    }

    public static boolean isDeferredWorkSettled() {
        if (!deferredWorkSettled) {
            return false;
        }
        return lastSlowTickNanos == 0L
                || System.nanoTime() - lastSlowTickNanos >= QUIET_AFTER_SLOW_TICK_NANOS;
    }

    private static Field resolvePunchySettleTicksField() {
        if (punchyResolved) {
            return punchySettleTicksField;
        }
        punchyResolved = true;
        try {
            Class<?> punchyClient = Class.forName("punchy.client.PunchyClient");
            Field field = punchyClient.getDeclaredField("RESOURCE_RELOAD_SETTLE_TICKS");
            field.setAccessible(true);
            punchySettleTicksField = field;
        } catch (Throwable ignored) {
            punchySettleTicksField = null;
        }
        return punchySettleTicksField;
    }
}
