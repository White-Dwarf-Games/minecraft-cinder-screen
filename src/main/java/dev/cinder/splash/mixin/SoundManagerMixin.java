package dev.cinder.splash.mixin;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

import dev.cinder.splash.CinderSounds;
import net.minecraft.client.sound.Sound;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.client.sound.SoundSystem;
import net.minecraft.client.sound.WeightedSoundSet;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.floatprovider.ConstantFloatProvider;
import net.minecraft.util.profiler.Profiler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes the mod's own OGG sound files playable without depending on Fabric API
 * or on a mod resource pack: after every sound reload, the three Cinder sound
 * events are registered directly in the sound manager, backed by streams opened
 * from the mod's classpath/jar.
 */
@Mixin(SoundManager.class)
public abstract class SoundManagerMixin {
    @Shadow
    @Final
    private Map<Identifier, WeightedSoundSet> sounds;

    @Shadow
    @Final
    private Map<Identifier, Resource> soundResources;

    @Shadow
    @Final
    private SoundSystem soundSystem;

    @Inject(
            method = "apply(Lnet/minecraft/client/sound/SoundManager$SoundList;Lnet/minecraft/resource/ResourceManager;Lnet/minecraft/util/profiler/Profiler;)V",
            at = @At("TAIL")
    )
    private void cinder$registerSounds(@Coerce Object soundList, ResourceManager resourceManager, Profiler profiler, CallbackInfo ci) {
        register("fire_bed");
        register("ignite");
        register("burn_whoosh");
        soundSystem.reloadSounds();
    }

    private void register(String name) {
        try {
            Identifier eventId = new Identifier(CinderSounds.NAMESPACE, name);
            String internalName = CinderSounds.NAMESPACE + ":" + name;
            Sound sound = new Sound(internalName, ConstantFloatProvider.create(1.0f), ConstantFloatProvider.create(1.0f), 1,
                    Sound.RegistrationType.FILE, false, false, 16);
            WeightedSoundSet set = new WeightedSoundSet(eventId, null);
            set.add(sound);
            sounds.put(eventId, set);
            soundResources.put(sound.getLocation(), new Resource(null, () -> CinderSounds.openAsset("sounds/" + name + ".ogg")));
        } catch (Throwable t) {
            CinderSounds.LOGGER.warn("Could not register Cinder sound {}", name, t);
        }
    }
}
