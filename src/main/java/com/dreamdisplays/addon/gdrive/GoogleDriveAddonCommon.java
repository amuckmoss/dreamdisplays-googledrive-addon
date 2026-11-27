package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.server.DreamDisplaysServer;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common / Server entrypoint for the Fabric loader.
 */
public class GoogleDriveAddonCommon implements ModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveAddonCommon.class);

    static {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
    }

    @Override
    public void onInitialize() {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
        LOGGER.info("[GDrive Addon] Initializing DreamDisplays-GDrive-PlayBack-Addon v1.0.1 on common/server (Fabric)...");

        try {
            DreamDisplaysServer.onReady(() -> {
                try {
                    DreamDisplaysServer.register(new GoogleDriveServerAddon());
                    LOGGER.info("[GDrive Addon] GoogleDriveServerAddon successfully registered with DreamDisplaysServer.");
                } catch (Exception e) {
                    LOGGER.warn("[GDrive Addon] Server registration note: {}", e.getMessage());
                }
            });
        } catch (Throwable t) {
            // Server API may not be active if purely client-side environment
            LOGGER.debug("[GDrive Addon] DreamDisplaysServer not available: {}", t.getMessage());
        }
    }
}
