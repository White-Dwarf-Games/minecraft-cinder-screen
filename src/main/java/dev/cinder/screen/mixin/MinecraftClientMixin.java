package dev.cinder.screen.mixin;

import dev.cinder.screen.CinderDiagnostics;
import dev.cinder.screen.CinderLoadingScreen;
import dev.cinder.screen.CinderStartupGate;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.world.ClientWorld;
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

    @Inject(method = "joinWorld", at = @At("HEAD"))
    private void cinder$joinWorld(ClientWorld world, CallbackInfo ci) {
        CinderLoadingScreen.beginWorldJoin();
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screen/Screen;)V", at = @At("HEAD"))
    private void cinder$disconnect(Screen screen, CallbackInfo ci) {
        CinderLoadingScreen.endLoading();
    }
}
