package dev.cinder.splash.mixin;

import dev.cinder.splash.CinderLoadingScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.DownloadingTerrainScreen;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Terrain loading screen shown while joining a world or server. */
@Mixin(DownloadingTerrainScreen.class)
public abstract class DownloadingTerrainScreenMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void cinder$render(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        // Only style joins triggered by a world/server load; keep respawns vanilla.
        if (!CinderLoadingScreen.isEnabled() || !CinderLoadingScreen.isLoadActive()) {
            return;
        }
        if (CinderLoadingScreen.renderSafe(context, Text.translatable("multiplayer.downloadingTerrain"),
                CinderLoadingScreen.animatedProgress())) {
            ci.cancel();
        }
    }
}
