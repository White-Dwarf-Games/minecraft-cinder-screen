package dev.cinder.splash.mixin;

import dev.cinder.splash.CinderCapture;
import dev.cinder.splash.CinderCinematic;
import dev.cinder.splash.CinderDiagnostics;
import dev.cinder.splash.CinderLoadingScreen;
import dev.cinder.splash.CinderRenderer;
import dev.cinder.splash.CinderSplashClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow
    @Final
    MinecraftClient client;

    @Inject(method = "render", at = @At("HEAD"))
    private void cinder$renderHead(float tickDelta, long startTime, boolean tick, CallbackInfo ci) {
        CinderDiagnostics.gameHead();
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void cinder$renderTail(float tickDelta, long startTime, boolean tick, CallbackInfo ci) {
        CinderDiagnostics.gameTail();
        try {
            if (CinderCinematic.isTailActive()) {
                float time = CinderCinematic.advance();
                CinderCinematic.updateSounds();
                if (time >= CinderCinematic.T_TAIL_END) {
                    CinderCinematic.finish();
                    CinderSplashClient.LOGGER.info("Cinder ember tail finished at {}s", time);
                } else {
                    CinderRenderer.get().renderTailFrame(time);
                    return;
                }
            }
            CinderCapture.onIdleFrame(client);
        } catch (Throwable t) {
            CinderSplashClient.LOGGER.error("Cinder ember tail failed", t);
            CinderCinematic.markRendererFailed();
        }
        CinderLoadingScreen.renderGlobalReveal(client);
    }
}
