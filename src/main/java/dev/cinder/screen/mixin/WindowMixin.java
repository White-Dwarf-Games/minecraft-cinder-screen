package dev.cinder.screen.mixin;

import dev.cinder.screen.CinderDiagnostics;
import net.minecraft.client.util.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
public abstract class WindowMixin {
    @Inject(method = "swapBuffers", at = @At("HEAD"))
    private void cinder$swapHead(CallbackInfo ci) {
        CinderDiagnostics.swapHead();
    }

    @Inject(method = "swapBuffers", at = @At("TAIL"))
    private void cinder$swapTail(CallbackInfo ci) {
        CinderDiagnostics.swapTail();
    }
}
