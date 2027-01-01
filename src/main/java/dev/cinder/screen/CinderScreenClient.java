package dev.cinder.screen;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CinderScreenClient implements ClientModInitializer {
    public static final String MOD_ID = "cinder_screen";
    public static final Logger LOGGER = LoggerFactory.getLogger("Cinder Screen");

    @Override
    public void onInitializeClient() {
        CinderConfig config = CinderConfig.get();
        LOGGER.info("Cinder Screen ready (splashEnabled={}, loadingEnabled={}, volume={})",
                config.splashEnabled, config.loadingEnabled, config.volume);
    }
}
