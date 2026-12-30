package dev.cinder.splash.mixin;

import java.util.Optional;
import java.util.function.Consumer;

import dev.cinder.splash.CinderCinematic;
import dev.cinder.splash.CinderConfig;
import dev.cinder.splash.CinderRenderer;
import dev.cinder.splash.CinderSplashClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.SplashOverlay;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.resource.ResourceReload;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SplashOverlay.class)
public abstract class SplashOverlayMixin {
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
        if (CinderConfig.get().enabled && !reloading && !CinderCinematic.hasTailFinished()) {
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
        if (!CinderConfig.get().enabled) {
            return;
        }

        // Replicate vanilla's reload completion once the reload future is done.
        if (reloadCompleteTime == -1L && reload.isComplete()) {
            CinderSplashClient.LOGGER.info("Initial reload complete (screen={})",
                    client.currentScreen == null ? "null" : client.currentScreen.getClass().getName());
            try {
                reload.throwException();
                exceptionHandler.accept(Optional.empty());
            } catch (Throwable t) {
                exceptionHandler.accept(Optional.of(t));
            }
            reloadCompleteTime = Util.getMeasuringTimeMs();
            if (client.currentScreen != null) {
                client.currentScreen.init(client, context.getScaledWindowWidth(), context.getScaledWindowHeight());
            }
        }
        if (reloadCompleteTime == -1L) {
            // Still loading: vanilla draws the red splash (without progress bar).
            return;
        }

        Screen screen = client.currentScreen;
        boolean active = CinderCinematic.isActive();
        if (!active) {
            if (CinderCinematic.canStart() && screen instanceof TitleScreen) {
                CinderCinematic.start();
                active = true;
                // Skip the title screen's one-second panorama fade-in so the
                // live menu is at full brightness when the final burn reveals it.
                ((TitleScreenAccessor) screen).cinder$setBackgroundFadeStart(Util.getMeasuringTimeMs() - 5000L);
                CinderSplashClient.LOGGER.info("Cinder cinematic starting");
            } else {
                CinderSplashClient.LOGGER.info("Cinder cinematic skipped (canStart={}, screen={})",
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
            CinderSplashClient.LOGGER.info("Cinder overlay finished at {}s; entering ember tail", time);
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
            CinderSplashClient.LOGGER.error("Cinder cinematic failed; falling back to the vanilla title screen", t);
            CinderCinematic.markRendererFailed();
            client.setOverlay(null);
        }
        ci.cancel();
    }
}
