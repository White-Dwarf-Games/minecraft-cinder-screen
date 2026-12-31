package dev.cinder.splash;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CinderSplashClient implements ClientModInitializer {
    public static final String MOD_ID = "cinder_splash";
    public static final Logger LOGGER = LoggerFactory.getLogger("Cinder Splash");

    @Override
    public void onInitializeClient() {
        CinderConfig config = CinderConfig.get();
        LOGGER.info("Cinder Splash ready (enabled={}, loadingEnabled={}, volume={})",
                config.enabled, config.loadingEnabled, config.volume);
    }
}
