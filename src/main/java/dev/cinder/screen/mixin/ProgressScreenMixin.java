package dev.cinder.screen.mixin;

import dev.cinder.screen.CinderLoadingScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ProgressScreen;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Generic progress screen used while joining a world (titled) and while
 * disconnecting/saving (untitled). Only titled progress screens are styled so
 * disconnect/save progress keeps its vanilla look.
 */
@Mixin(ProgressScreen.class)
public abstract class ProgressScreenMixin {
    @Shadow
    private Text title;

    @Shadow
    private int progress;

    @Shadow
    private boolean done;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void cinder$render(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (title == null || !CinderLoadingScreen.isEnabled()) {
            return;
        }
        if (done) {
            // Hold the loading screen while it fades to black, then close it.
            CinderLoadingScreen.beginFadeOut();
            if (CinderLoadingScreen.renderSafe(context, title, 1.0f)) {
                ci.cancel();
                if (CinderLoadingScreen.isFadeOutComplete()) {
                    MinecraftClient.getInstance().setScreen(null);
                    CinderLoadingScreen.finishFadeOut();
                }
            } else {
                CinderLoadingScreen.endLoading();
            }
            return;
        }
        CinderLoadingScreen.markLoadActive();
        float barProgress = progress > 0 ? progress / 100.0f : CinderLoadingScreen.animatedProgress();
        if (CinderLoadingScreen.renderSafe(context, title, barProgress)) {
            ci.cancel();
        }
    }
}
