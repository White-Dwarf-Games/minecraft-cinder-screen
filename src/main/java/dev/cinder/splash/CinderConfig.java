package dev.cinder.splash;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

/** Tiny properties config at config/cinder_splash.properties. */
public final class CinderConfig {
    private static final String FILE_NAME = "cinder_splash.properties";
    private static CinderConfig instance;

    public final boolean enabled;
    public final boolean loadingEnabled;
    public final float volume;

    private CinderConfig(boolean enabled, boolean loadingEnabled, float volume) {
        this.enabled = enabled;
        this.loadingEnabled = loadingEnabled;
        this.volume = volume;
    }

    public static synchronized CinderConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static CinderConfig load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        Properties props = new Properties();
        boolean enabled = true;
        boolean loadingEnabled = true;
        float volume = 1.0f;
        if (Files.isRegularFile(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            } catch (IOException e) {
                CinderSplashClient.LOGGER.warn("Could not read {}, using defaults", path, e);
            }
            enabled = Boolean.parseBoolean(props.getProperty("enabled", "true").trim());
            loadingEnabled = Boolean.parseBoolean(props.getProperty("loadingEnabled", "true").trim());
            try {
                volume = Float.parseFloat(props.getProperty("volume", "1.0").trim());
            } catch (NumberFormatException e) {
                volume = 1.0f;
            }
            volume = Math.max(0.0f, Math.min(1.0f, volume));
        } else {
            props.setProperty("enabled", "true");
            props.setProperty("loadingEnabled", "true");
            props.setProperty("volume", "1.0");
            try {
                Path parent = path.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                try (OutputStream out = Files.newOutputStream(path)) {
                    props.store(out, "Cinder Splash\n"
                            + "enabled: show the Cinder burn cinematic on the first title screen of each launch\n"
                            + "loadingEnabled: show the Cinder loading screen when opening a world or joining a server\n"
                            + "volume: 0.0 - 1.0 multiplier applied to the splash sound cue");
                }
            } catch (IOException e) {
                CinderSplashClient.LOGGER.warn("Could not write default config {}", path, e);
            }
        }
        return new CinderConfig(enabled, loadingEnabled, volume);
    }
}
