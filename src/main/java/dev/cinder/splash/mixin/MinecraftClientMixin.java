package dev.cinder.splash.mixin;

import dev.cinder.splash.CinderDiagnostics;
import dev.cinder.splash.CinderStartupGate;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void cinder$renderHead(boolean tick, CallbackInfo ci) {
        CinderDiagnostics.renderHead();
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void cinder$renderTail(boolean tick, CallbackInfo ci) {
        CinderDiagnostics.renderTail();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void cinder$tickHead(CallbackInfo ci) {
        CinderDiagnostics.tickHead();
        CinderStartupGate.onClientTickStart();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void cinder$tickTail(CallbackInfo ci) {
        CinderDiagnostics.tickTail();
        CinderStartupGate.onClientTickEnd();
    }
}
