package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.DreamDisplays;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entrypoint for the Fabric loader.
 * Integrates with DreamDisplays as soon as the mod finishes loading.
 */
public class GoogleDriveAddonClient implements ClientModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveAddonClient.class);

    static {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
    }

    @Override
    public void onInitializeClient() {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
        LOGGER.info("[GDrive Addon] Initializing DreamDisplays-GDrive-PlayBack-Addon v1.0.1 on client (Fabric)...");

        DreamDisplays.onReady(() -> {
            try {
                LOGGER.info("[GDrive Addon] DreamDisplays API is ready. Registering Google Drive Addon and Resolver...");
                DreamDisplays.register(new GoogleDriveAddon());
                DreamDisplays.getResolvers().register(GoogleDriveResolver.INSTANCE);
                LOGGER.info("[GDrive Addon] Registration complete. Google Drive videos will now play with high quality and buffer sync!");
            } catch (Exception e) {
                LOGGER.error("[GDrive Addon] Failed to register with DreamDisplays API: {}", e.getMessage(), e);
            }
        });
    }
}
