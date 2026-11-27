package com.dreamdisplays.addon.gdrive.forge;

import com.dreamdisplays.addon.gdrive.GoogleDriveAddon;
import com.dreamdisplays.addon.gdrive.GoogleDriveResolver;
import com.dreamdisplays.addon.gdrive.GoogleDriveServerAddon;
import com.dreamdisplays.api.DreamDisplays;
import com.dreamdisplays.api.server.DreamDisplaysServer;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Forge mod entrypoint for DreamDisplays-GDrive-PlayBack-Addon (Minecraft 1.18.2, 1.19.4, 1.20.1).
 * Registers the client resolver/addon on client distributions and the server sync coordinator
 * on both dedicated servers and integrated singleplayer servers.
 */
@Mod("dreamdisplays_gdrive")
public final class GoogleDriveForgeMod {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveForgeMod.class);

    static {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
    }

    public GoogleDriveForgeMod() {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}

        LOGGER.info("[GDrive Addon] Initializing DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (Forge)...");

        if (FMLEnvironment.dist.isClient()) {
            try {
                DreamDisplays.onReady(() -> {
                    try {
                        LOGGER.info("[GDrive Addon] DreamDisplays client API ready (Forge). Registering Google Drive Addon and Resolver...");
                        DreamDisplays.register(new GoogleDriveAddon());
                        DreamDisplays.getResolvers().register(GoogleDriveResolver.INSTANCE);
                        LOGGER.info("[GDrive Addon] Client registration complete (Forge).");
                    } catch (Exception e) {
                        LOGGER.error("[GDrive Addon] Failed to register client addon on Forge: {}", e.getMessage(), e);
                    }
                });
            } catch (Throwable t) {
                LOGGER.warn("[GDrive Addon] Client API hook note (Forge): {}", t.getMessage());
            }
        }

        try {
            DreamDisplaysServer.onReady(() -> {
                try {
                    DreamDisplaysServer.register(new GoogleDriveServerAddon());
                    LOGGER.info("[GDrive Addon] GoogleDriveServerAddon successfully registered with DreamDisplaysServer (Forge).");
                } catch (Exception e) {
                    LOGGER.warn("[GDrive Addon] Server registration note (Forge): {}", e.getMessage());
                }
            });
        } catch (Throwable t) {
            LOGGER.debug("[GDrive Addon] DreamDisplaysServer not available on this side: {}", t.getMessage());
        }
    }
}
