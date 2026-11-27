package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.Display;
import com.dreamdisplays.api.DreamDisplays;
import com.dreamdisplays.api.addon.Addon;
import com.dreamdisplays.api.addon.AddonContext;
import com.dreamdisplays.api.addon.AddonLifecycle;
import com.dreamdisplays.api.addon.AddonSide;
import com.dreamdisplays.api.addon.OnDisplay;
import com.dreamdisplays.api.addon.OnFailed;
import com.dreamdisplays.api.addon.OnPlaying;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DreamDisplays Addon implementation for Google Drive video support.
 * Automatically wires into the DreamDisplays lifecycle, registers the custom resolver,
 * and monitors playback for optimal quality and multiplayer synchronization.
 */
@Addon(
        id = "dreamdisplays-gdrive",
        name = "DreamDisplays-GDrive-PlayBack-Addon",
        version = "1.0.1",
        description = "Flawless Google Drive video playback with multi-resolution, full scrubbing, and buffer sync.",
        side = AddonSide.CLIENT
)
public class GoogleDriveAddon implements AddonLifecycle {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveAddon.class);

    @Override
    public void onEnable(AddonContext context) {
        LOGGER.info("[GDrive Addon] Enabling DreamDisplays Google Drive Addon...");

        // Register GoogleDriveResolver into the DreamDisplays resolver chain
        try {
            DreamDisplays.getResolvers().register(GoogleDriveResolver.INSTANCE);
            LOGGER.info("[GDrive Addon] GoogleDriveResolver successfully registered into DreamDisplays.resolvers (priority 100).");
        } catch (Exception e) {
            LOGGER.error("[GDrive Addon] Failed to register GoogleDriveResolver into resolvers: {}", e.getMessage(), e);
        }
    }

    @Override
    public void onDisable() {
        LOGGER.info("[GDrive Addon] Disabling DreamDisplays Google Drive Addon...");
        try {
            DreamDisplays.getResolvers().unregister(GoogleDriveResolver.INSTANCE);
        } catch (Exception ignored) {}
        try {
            GoogleDriveStreamProxy.getInstance().close();
        } catch (Exception ignored) {}
    }

    @OnDisplay
    public void onDisplayTracked(Display display) {
        LOGGER.debug("[GDrive Addon] Display tracked: id={}", display.getId());
    }

    @OnPlaying
    public void onDisplayPlaying(Display display) {
        LOGGER.debug("[GDrive Addon] Display started playing: id={}", display.getId());
    }

    @OnFailed
    public void onDisplayFailed(Display display) {
        LOGGER.warn("[GDrive Addon] Display failed: id={}", display.getId());
    }
}
