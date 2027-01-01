package dev.cinder.screen;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

/** Settings at config/cinder_screen.properties plus editable text lists under config/cinder_screen/. */
public final class CinderConfig {
    private static final String FILE_NAME = "cinder_screen.properties";
    private static final String DIR_NAME = "cinder_screen";
    private static final String TIPS_FILE = "loading_tips.txt";
    private static final String BACKGROUNDS_FILE = "loading_backgrounds.txt";
    private static final String BACKGROUNDS_DIR = "backgrounds";
    private static final String TIPS_ASSET = "loading/loading_tips.txt";
    private static final String BACKGROUNDS_ASSET = "loading/loading_backgrounds.txt";
    private static final String BACKGROUNDS_ASSET_DIR = "loading/backgrounds/";
    private static final List<String> DEFAULT_TIPS = List.of("The world is yours\nto shape.");
    private static final List<String> DEFAULT_BACKGROUNDS = List.of("world_01.jpg");
    private static CinderConfig instance;

    public final boolean splashEnabled;
    public final boolean loadingEnabled;
    public final float volume;
    public final List<String> loadingTips;
    public final List<String> loadingBackgrounds;
    public final int rotationSeconds;

    private CinderConfig(boolean splashEnabled, boolean loadingEnabled, float volume,
                         List<String> loadingTips, List<String> loadingBackgrounds, int rotationSeconds) {
        this.splashEnabled = splashEnabled;
        this.loadingEnabled = loadingEnabled;
        this.volume = volume;
        this.loadingTips = loadingTips;
        this.loadingBackgrounds = loadingBackgrounds;
        this.rotationSeconds = rotationSeconds;
    }

    public static synchronized CinderConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static CinderConfig load() {
        Path configDir = FabricLoader.getInstance().getConfigDir();
        Path path = configDir.resolve(FILE_NAME);
        boolean configExisted = Files.isRegularFile(path);
        Properties props = new Properties();
        boolean splashEnabled = true;
        boolean loadingEnabled = true;
        float volume = 1.0f;
        int rotationSeconds = 5;
        if (configExisted) {
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            } catch (IOException e) {
                CinderScreenClient.LOGGER.warn("Could not read {}, using defaults", path, e);
            }
            // `enabled` is accepted for compatibility with earlier config files.
            String legacyEnabled = props.getProperty("enabled", "true").trim();
            splashEnabled = Boolean.parseBoolean(props.getProperty("splashEnabled", legacyEnabled).trim());
            loadingEnabled = Boolean.parseBoolean(props.getProperty("loadingEnabled", legacyEnabled).trim());
            try {
                rotationSeconds = Math.max(1, Math.min(3600,
                        Integer.parseInt(props.getProperty("rotationSeconds", "5").trim())));
            } catch (NumberFormatException ignored) {
                rotationSeconds = 5;
            }
            try {
                volume = Float.parseFloat(props.getProperty("volume", "1.0").trim());
            } catch (NumberFormatException e) {
                volume = 1.0f;
            }
            volume = Math.max(0.0f, Math.min(1.0f, volume));
        }

        boolean needsConfigWrite = !configExisted
                || !props.containsKey("splashEnabled")
                || !props.containsKey("loadingEnabled")
                || !props.containsKey("volume")
                || !props.containsKey("rotationSeconds")
                || props.containsKey("enabled")
                || props.containsKey("loadingTips")
                || props.containsKey("loadingBackgrounds");
        if (needsConfigWrite) {
            props.remove("enabled");
            props.remove("loadingTips");
            props.remove("loadingBackgrounds");
            props.setProperty("splashEnabled", Boolean.toString(splashEnabled));
            props.setProperty("loadingEnabled", Boolean.toString(loadingEnabled));
            props.setProperty("volume", Float.toString(volume));
            props.setProperty("rotationSeconds", Integer.toString(rotationSeconds));
            try {
                Path parent = path.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                try (OutputStream out = Files.newOutputStream(path)) {
                    props.store(out, "Cinder Screen\n"
                            + "splashEnabled: show the title-screen burn cinematic\n"
                            + "loadingEnabled: show the Cinder loading screen when opening a world or joining a server\n"
                            + "rotationSeconds: seconds between random tip/background selections\n"
                            + "volume: 0.0 - 1.0 multiplier applied to the splash sound cue\n"
                            + "Tip and background lists live in config/cinder_screen/loading_tips.txt and loading_backgrounds.txt");
                }
            } catch (IOException e) {
                CinderScreenClient.LOGGER.warn("Could not write config {}", path, e);
            }
        }

        Path dataDir = configDir.resolve(DIR_NAME);
        Path tipsPath = dataDir.resolve(TIPS_FILE);
        Path backgroundsPath = dataDir.resolve(BACKGROUNDS_FILE);
        Path backgroundsDir = dataDir.resolve(BACKGROUNDS_DIR);
        ensureBundledFile(tipsPath, TIPS_ASSET);
        ensureBundledFile(backgroundsPath, BACKGROUNDS_ASSET);

        List<String> backgrounds = new ArrayList<>();
        for (String name : readLines(backgroundsPath, false)) {
            if (!isSafeFileName(name)) {
                CinderScreenClient.LOGGER.warn("Ignoring invalid loading background filename '{}'", name);
                continue;
            }
            backgrounds.add(name);
        }
        if (backgrounds.isEmpty()) {
            backgrounds.addAll(readAssetLines(BACKGROUNDS_ASSET, false));
        }
        if (backgrounds.isEmpty()) {
            backgrounds.addAll(DEFAULT_BACKGROUNDS);
        }
        for (String name : backgrounds) {
            if (isSafeFileName(name)) {
                ensureBundledFile(backgroundsDir.resolve(name), BACKGROUNDS_ASSET_DIR + name);
            }
        }

        List<String> tips = readLines(tipsPath, true);
        if (tips.isEmpty()) {
            tips = readAssetLines(TIPS_ASSET, true);
        }
        if (tips.isEmpty()) {
            tips = DEFAULT_TIPS;
        }
        return new CinderConfig(splashEnabled, loadingEnabled, volume, List.copyOf(tips),
                List.copyOf(backgrounds), rotationSeconds);
    }

    private static boolean isSafeFileName(String name) {
        return !name.isEmpty() && !name.equals(".") && !name.equals("..")
                && !name.contains("/") && !name.contains("\\");
    }

    private static void ensureBundledFile(Path target, String resourcePath) {
        if (Files.exists(target)) {
            return;
        }
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (InputStream in = CinderSounds.openAsset(resourcePath)) {
                Files.copy(in, target);
            }
        } catch (IOException e) {
            CinderScreenClient.LOGGER.warn("Could not create bundled loading resource {}", target, e);
        }
    }

    private static List<String> readLines(Path file, boolean tips) {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            return parseLines(Files.readAllLines(file, StandardCharsets.UTF_8), tips);
        } catch (IOException e) {
            CinderScreenClient.LOGGER.warn("Could not read {}", file, e);
            return List.of();
        }
    }

    private static List<String> readAssetLines(String resourcePath, boolean tips) {
        try (InputStream in = CinderSounds.openAsset(resourcePath)) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return parseLines(List.of(content.split("\\R", -1)), tips);
        } catch (IOException e) {
            CinderScreenClient.LOGGER.warn("Could not read bundled resource {}", resourcePath, e);
            return List.of();
        }
    }

    private static List<String> parseLines(List<String> rawLines, boolean tips) {
        List<String> result = new ArrayList<>();
        if (!tips) {
            for (String raw : rawLines) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                result.add(line);
            }
            return List.copyOf(result);
        }

        // Tips are paragraphs: lines inside a paragraph are rendered as lines of
        // one tip, and blank lines separate tips. This avoids escape sequences.
        List<String> current = new ArrayList<>();
        for (String raw : rawLines) {
            String line = raw.trim();
            if (line.startsWith("#")) {
                continue;
            }
            if (line.isEmpty()) {
                if (!current.isEmpty()) {
                    result.add(String.join("\n", current));
                    current.clear();
                }
            } else {
                current.add(line);
            }
        }
        if (!current.isEmpty()) {
            result.add(String.join("\n", current));
        }
        return List.copyOf(result);
    }
}
