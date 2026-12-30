package dev.cinder.splash.mixin;

import net.minecraft.client.gui.screen.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Lets the cinematic start the title screen's panorama at full brightness, so
 * the live menu revealed by the final burn is not dimmed by the vanilla
 * one-second background fade-in.
 */
@Mixin(TitleScreen.class)
public interface TitleScreenAccessor {
    @Accessor("backgroundFadeStart")
    void cinder$setBackgroundFadeStart(long timeMs);
}
