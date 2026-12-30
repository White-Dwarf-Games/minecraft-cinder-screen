package dev.cinder.splash;

import java.io.IOException;
import java.io.InputStream;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sound events for the cinematic. The audio files and the private sound manager
 * entries are supplied by {@code SoundManagerMixin}; playback goes through the
 * vanilla sound engine, so the master volume slider and pause behaviour apply.
 */
public final class CinderSounds {
    public static final String NAMESPACE = CinderSplashClient.MOD_ID;
    public static final Logger LOGGER = LoggerFactory.getLogger("Cinder Splash");

    public static final SoundEvent FIRE_BED = SoundEvent.of(new Identifier(NAMESPACE, "fire_bed"));
    public static final SoundEvent IGNITE = SoundEvent.of(new Identifier(NAMESPACE, "ignite"));
    public static final SoundEvent BURN_WHOOSH = SoundEvent.of(new Identifier(NAMESPACE, "burn_whoosh"));

    private CinderSounds() {
    }

    /** Opens one of the mod's own assets straight from the classpath / mod jar. */
    public static InputStream openAsset(String path) throws IOException {
        InputStream in = CinderSounds.class.getClassLoader().getResourceAsStream("assets/" + NAMESPACE + "/" + path);
        if (in == null) {
            throw new IOException("Missing mod asset " + path);
        }
        return in;
    }

    public static void play(SoundEvent event, float gain, float pitch) {
        float volume = gain * CinderConfig.get().volume;
        if (volume <= 0.001f) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        client.getSoundManager().play(PositionedSoundInstance.master(event, pitch, Math.min(1.0f, volume)));
    }
}
