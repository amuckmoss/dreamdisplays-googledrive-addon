package com.dreamdisplays.addon.gdrive.neoforge;

import com.dreamdisplays.addon.gdrive.GoogleDriveServerAddon;
import com.dreamdisplays.api.server.DreamDisplaysServer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common/Server NeoForge mod entrypoint for DreamDisplays-GDrive-PlayBack-Addon
 * (Minecraft 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3).
 * Runs on both dedicated servers and integrated singleplayer servers.
 */
@Mod("dreamdisplays_gdrive")
public final class GoogleDriveNeoForgeServerMod {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveNeoForgeServerMod.class);

    static {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
    }

    public GoogleDriveNeoForgeServerMod() {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}

        LOGGER.info("[GDrive Addon] Initializing DreamDisplays-GDrive-PlayBack-Addon v1.0.1 on common/server (NeoForge)...");

        try {
            DreamDisplaysServer.onReady(() -> {
                try {
                    DreamDisplaysServer.register(new GoogleDriveServerAddon());
                    LOGGER.info("[GDrive Addon] GoogleDriveServerAddon successfully registered with DreamDisplaysServer (NeoForge).");
                } catch (Exception e) {
                    LOGGER.warn("[GDrive Addon] Server registration note (NeoForge): {}", e.getMessage());
                }
            });
        } catch (Throwable t) {
            LOGGER.debug("[GDrive Addon] DreamDisplaysServer not available on this side: {}", t.getMessage());
        }
    }
}
