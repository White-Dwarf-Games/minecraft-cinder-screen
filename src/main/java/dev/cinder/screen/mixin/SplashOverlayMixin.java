package dev.cinder.screen.mixin;

import java.util.Optional;
import java.util.function.Consumer;

import dev.cinder.screen.CinderCinematic;
import dev.cinder.screen.CinderConfig;
import dev.cinder.screen.CinderDiagnostics;
import dev.cinder.screen.CinderRenderer;
import dev.cinder.screen.CinderStartupGate;
import dev.cinder.screen.CinderScreenClient;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.SplashOverlay;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.resource.ResourceReload;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.lwjgl.opengl.GL11;

@Mixin(SplashOverlay.class)
public abstract class SplashOverlayMixin {
    @Unique
    private static final Identifier CINDER$MOJANG_LOGO = new Identifier("textures/gui/title/mojangstudios.png");

    @Unique
    private boolean cinder$rendererWarmedUp;
    @Unique
    private boolean cinder$reloadSetupComplete;
    @Unique
    private boolean cinder$handoffFrameRendered;
    @Unique
    private boolean cinder$titleScreenWarmedUp;
    @Unique
    private long cinder$lastSplashRenderStart;
    @Unique
    private int cinder$intervalSamples;

    @Shadow
    @Final
    private MinecraftClient client;

    @Shadow
    @Final
    private ResourceReload reload;

    @Shadow
    @Final
    private Consumer<Optional<Throwable>> exceptionHandler;

    @Shadow
    private long reloadCompleteTime;

    @Shadow
    @Final
    private boolean reloading;

    @Inject(method = "renderProgressBar", at = @At("HEAD"), cancellable = true)
    private void cinder$hideProgressBar(DrawContext context, int minX, int minY, int maxX, int maxY, float opacity, CallbackInfo ci) {
        // Initial loading keeps the vanilla red screen and wordmark but hides
        // the bar. In-game resource reloads keep their normal overlay.
        if (CinderConfig.get().splashEnabled && !reloading && !CinderCinematic.hasTailFinished()) {
            ci.cancel();
        }
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void cinder$render(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (reloading) {
            // Resource reload overlay (e.g. F3+T): cancel any running cinematic
            // and use the vanilla path.
            if (CinderCinematic.isBusy()) {
                CinderCinematic.abort();
            }
            return;
        }
        if (!CinderConfig.get().splashEnabled) {
            return;
        }

        long renderStart = System.nanoTime();
        CinderDiagnostics.markSplashRenderStart(renderStart);
        if (CinderCinematic.isActive() && cinder$lastSplashRenderStart != 0L) {
            long intervalMs = (renderStart - cinder$lastSplashRenderStart) / 1_000_000L;
            if (intervalMs >= 30L) {
                CinderScreenClient.LOGGER.info("Cinder slow frame gap {} ms before t={}s",
                        intervalMs, String.format(java.util.Locale.ROOT, "%.3f", CinderCinematic.time()));
            }
            cinder$intervalSamples++;
        }
        cinder$lastSplashRenderStart = renderStart;

        // Replicate vanilla's reload completion once the reload future is done.
        if (reloadCompleteTime == -1L && reload.isComplete()) {
            long reloadHandlingStart = System.nanoTime();
            CinderScreenClient.LOGGER.info("Initial reload complete (screen={})",
                    client.currentScreen == null ? "null" : client.currentScreen.getClass().getName());
            try {
                reload.throwException();
                exceptionHandler.accept(Optional.empty());
            } catch (Throwable t) {
                exceptionHandler.accept(Optional.of(t));
            }
            CinderScreenClient.LOGGER.info("Initial reload exception handling took {} ms",
                    (System.nanoTime() - reloadHandlingStart) / 1_000_000L);
            reloadCompleteTime = Util.getMeasuringTimeMs();
            if (client.currentScreen != null) {
                long screenInitStart = System.nanoTime();
                client.currentScreen.init(client, context.getScaledWindowWidth(), context.getScaledWindowHeight());
                CinderScreenClient.LOGGER.info("Initial screen.init took {} ms ({})",
                        (System.nanoTime() - screenInitStart) / 1_000_000L,
                        client.currentScreen.getClass().getName());
            }
            CinderScreenClient.LOGGER.info("Initial reload-completion handler took {} ms",
                    (System.nanoTime() - reloadHandlingStart) / 1_000_000L);
            cinder$reloadSetupComplete = true;
            if (!cinder$rendererWarmedUp) {
                cinder$warmUpRenderer();
            }
            // Explicitly hold the completed loading screen for one presented
            // frame. Vanilla's own post-reload fade can otherwise advance in
            // this same callback before the cinematic gets its first frame.
            cinder$drawHandoffFrame(context);
            context.draw();
            cinder$handoffFrameRendered = true;
            CinderStartupGate.beginTitleScreen();
            ci.cancel();
            return;
        }
        if (reloadCompleteTime == -1L) {
            // Use an early loading-screen frame to initialize and prime the GL
            // pipeline, well before the title screen and cinematic transition.
            cinder$warmUpRenderer();
            return;
        }

        Screen screen = client.currentScreen;
        if (!cinder$rendererWarmedUp && CinderCinematic.canStart() && screen instanceof TitleScreen) {
            // Rare fast-load path: keep this frame on the vanilla red splash,
            // then begin the cinematic on the next frame after warm-up.
            cinder$warmUpRenderer();
            return;
        }
        boolean active = CinderCinematic.isActive();
        if (!active) {
            boolean ready = cinder$reloadSetupComplete && cinder$rendererWarmedUp && cinder$handoffFrameRendered;
            if (CinderCinematic.canStart() && ready && screen instanceof TitleScreen) {
                if (!cinder$titleScreenWarmedUp) {
                    // Render the title screen once while the held red frame
                    // covers it, so first-use panorama/GUI work does not hitch
                    // the later burn-away reveal.
                    cinder$warmUpTitleScreen(context, screen, mouseX, mouseY, delta);
                    cinder$titleScreenWarmedUp = true;
                    cinder$drawHandoffFrame(context);
                    context.draw();
                    ci.cancel();
                    return;
                }
                if (!CinderStartupGate.isDeferredWorkSettled()) {
                    // Keep holding the final loading frame while another mod
                    // finishes deferred title-screen work.
                    cinder$drawHandoffFrame(context);
                    context.draw();
                    ci.cancel();
                    return;
                }
                CinderScreenClient.LOGGER.info("Cinder readiness gate passed (reloadSetup={}, rendererWarm={}, redFrameRendered={}, titleWarm={})",
                        cinder$reloadSetupComplete, cinder$rendererWarmedUp, cinder$handoffFrameRendered,
                        cinder$titleScreenWarmedUp);
                CinderScreenClient.LOGGER.info("Cinder pre-start work in this render callback took {} ms",
                        (System.nanoTime() - renderStart) / 1_000_000L);
                CinderCinematic.start();
                active = true;
                // Skip the title screen's one-second panorama fade-in so the
                // live menu is at full brightness when the final burn reveals it.
                ((TitleScreenAccessor) screen).cinder$setBackgroundFadeStart(Util.getMeasuringTimeMs() - 5000L);
                CinderScreenClient.LOGGER.info("Cinder cinematic starting");
            } else {
                CinderScreenClient.LOGGER.info("Cinder cinematic skipped (canStart={}, screen={})",
                        CinderCinematic.canStart(), screen == null ? "null" : screen.getClass().getName());
                return;
            }
        }

        float time = CinderCinematic.advance();
        CinderCinematic.updateSounds();

        if (time >= CinderCinematic.T_FULL_END) {
            // Burn finished: drop the overlay, unlock input and let the live
            // menu draw normally. The ember tail is drawn by GameRenderer.
            CinderCinematic.enterTail();
            CinderScreenClient.LOGGER.info("Cinder overlay finished at {}s; entering ember tail", time);
            client.setOverlay(null);
            if (screen != null) {
                screen.renderWithTooltip(context, mouseX, mouseY, delta);
                context.draw();
            }
            ci.cancel();
            return;
        }

        try {
            CinderRenderer.get().renderOverlayFrame(context, screen, mouseX, mouseY, delta, time);
        } catch (Throwable t) {
            CinderScreenClient.LOGGER.error("Cinder cinematic failed; falling back to the vanilla title screen", t);
            CinderCinematic.markRendererFailed();
            client.setOverlay(null);
        }
        ci.cancel();
    }

    @Unique
    private void cinder$drawHandoffFrame(DrawContext context) {
        // Mirror the vanilla loading screen exactly: same brand red, same
        // dynamic wordmark geometry, and additive logo blending. Any mismatch
        // here reads as a flash/pop on the first frame of the fade.
        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();
        context.fill(0, 0, width, height, 0xFFEF323D);

        double logoH = Math.min(width * 0.75, height) * 0.25;
        int halfWidth = (int) (logoH * 2.0);
        int logoHeight = (int) logoH;
        int logoX = width / 2 - halfWidth;
        int logoY = height / 2 - (int) (logoH * 0.5);

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        context.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        context.drawTexture(CINDER$MOJANG_LOGO, logoX, logoY, halfWidth, logoHeight,
                0, 0, 512, 256, 512, 512);
        context.drawTexture(CINDER$MOJANG_LOGO, logoX + halfWidth, logoY, halfWidth, logoHeight,
                0, 256, 512, 256, 512, 512);
        context.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    @Unique
    private void cinder$warmUpTitleScreen(DrawContext context, Screen screen, int mouseX, int mouseY, float delta) {
        long start = System.nanoTime();
        try {
            screen.renderWithTooltip(context, mouseX, mouseY, delta);
            context.draw();
        } catch (Throwable t) {
            CinderScreenClient.LOGGER.error("Title screen warm-up failed; the title screen will still render normally", t);
        }
        CinderScreenClient.LOGGER.info("Cinder title-screen warm-up took {} ms",
                (System.nanoTime() - start) / 1_000_000L);
    }

    @Unique
    private void cinder$warmUpRenderer() {
        if (cinder$rendererWarmedUp) {
            return;
        }
        cinder$rendererWarmedUp = true;
        CinderDiagnostics.startWatchdog();
        try {
            net.minecraft.client.gl.Framebuffer main = client.getFramebuffer();
            CinderRenderer.get().warmUp(main.textureWidth, main.textureHeight);
        } catch (Throwable t) {
            CinderScreenClient.LOGGER.error("Cinder renderer warm-up failed; keeping the vanilla title screen", t);
            CinderCinematic.markRendererFailed();
        }
    }
}
