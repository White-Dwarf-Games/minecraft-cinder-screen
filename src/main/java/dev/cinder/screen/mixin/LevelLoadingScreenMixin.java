package dev.cinder.screen.mixin;

import dev.cinder.screen.CinderLoadingScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.WorldGenerationProgressTracker;
import net.minecraft.client.gui.screen.LevelLoadingScreen;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Singleplayer world generation screen. */
@Mixin(LevelLoadingScreen.class)
public abstract class LevelLoadingScreenMixin {
    @Shadow
    @Final
    private WorldGenerationProgressTracker progressProvider;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void cinder$render(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!CinderLoadingScreen.isEnabled()) {
            return;
        }
        CinderLoadingScreen.markLoadActive();
        int percentage = MathHelper.clamp(progressProvider.getProgressPercentage(), 0, 100);
        if (CinderLoadingScreen.renderSafe(context, Text.translatable("menu.generatingLevel"), percentage / 100.0f)) {
            ci.cancel();
        }
    }
}
