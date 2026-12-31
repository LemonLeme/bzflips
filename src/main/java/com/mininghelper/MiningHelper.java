package com.mininghelper;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

public class MiningHelper implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Config config = new Config();
        Path file = FabricLoader.getInstance().getConfigDir().resolve("mininghelper.json");
        var gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            if (Files.exists(file)) {
                Config loaded = gson.fromJson(Files.readString(file), Config.class);
                if (loaded != null) config = loaded;
            } else {
                Files.writeString(file, gson.toJson(config));
            }
        } catch (Exception e) {
            LoggerFactory.getLogger("mininghelper").warn("Bad config file, using defaults", e);
        }
        Corpses.init(config);
        if (config.cameraDebounce) CameraDebounce.init();
        if (config.abilityTimer) {
            Ability.init();
            if (config.pickobulusPreview) Pickobulus.init(config);
        }
    }
}
