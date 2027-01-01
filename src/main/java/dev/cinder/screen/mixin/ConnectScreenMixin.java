package dev.cinder.screen.mixin;

import dev.cinder.screen.CinderLoadingScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConnectScreen;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Multiplayer/server connection screen. */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {
    @Shadow
    private Text status;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void cinder$render(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!CinderLoadingScreen.isEnabled()) {
            return;
        }
        CinderLoadingScreen.markLoadActive();
        Text message = status != null ? status : Text.translatable("connect.connecting");
        if (CinderLoadingScreen.renderSafe(context, message, CinderLoadingScreen.animatedProgress())) {
            ci.cancel();
        }
    }
}
