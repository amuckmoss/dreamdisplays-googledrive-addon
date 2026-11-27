package com.dreamdisplays.addon.gdrive.neoforge;

import com.dreamdisplays.addon.gdrive.GoogleDriveAddon;
import com.dreamdisplays.addon.gdrive.GoogleDriveResolver;
import com.dreamdisplays.api.DreamDisplays;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-side NeoForge mod entrypoint for DreamDisplays-GDrive-PlayBack-Addon
 * (Minecraft 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3).
 */
@Mod(value = "dreamdisplays_gdrive", dist = Dist.CLIENT)
public final class GoogleDriveNeoForgeClientMod {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveNeoForgeClientMod.class);

    static {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
    }

    public GoogleDriveNeoForgeClientMod() {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}

        LOGGER.info("[GDrive Addon] Initializing DreamDisplays-GDrive-PlayBack-Addon v1.0.1 on client (NeoForge)...");

        try {
            DreamDisplays.onReady(() -> {
                try {
                    LOGGER.info("[GDrive Addon] DreamDisplays client API ready (NeoForge). Registering Google Drive Addon and Resolver...");
                    DreamDisplays.register(new GoogleDriveAddon());
                    DreamDisplays.getResolvers().register(GoogleDriveResolver.INSTANCE);
                    LOGGER.info("[GDrive Addon] Client registration complete (NeoForge).");
                } catch (Exception e) {
                    LOGGER.error("[GDrive Addon] Failed to register client addon on NeoForge: {}", e.getMessage(), e);
                }
            });
        } catch (Throwable t) {
            LOGGER.error("[GDrive Addon] Client API hook failed (NeoForge): {}", t.getMessage(), t);
        }
    }
}
