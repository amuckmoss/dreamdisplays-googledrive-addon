package com.dreamdisplays.addon.gdrive.paper;

import com.dreamdisplays.addon.gdrive.GoogleDriveServerAddon;
import com.dreamdisplays.addon.gdrive.GoogleDriveStreamProxy;
import com.dreamdisplays.api.server.DreamDisplaysServer;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Universal Paper / Spigot / Purpur / Folia plugin entrypoint for DreamDisplays-GDrive-PlayBack-Addon
 * (compatible with Minecraft 1.18 through 26.3 alongside DreamDisplays Paper 1.10.10).
 */
public final class GoogleDrivePaperPlugin extends JavaPlugin {

    private GoogleDriveServerAddon serverAddon;

    @Override
    public void onEnable() {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}

        getLogger().info("Enabling DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (Paper/Spigot/Folia)...");
        this.serverAddon = new GoogleDriveServerAddon();

        try {
            DreamDisplaysServer.onReady(() -> {
                try {
                    DreamDisplaysServer.register(this.serverAddon);
                    getLogger().info("GoogleDriveServerAddon registered with DreamDisplaysServer. Server-side Google Drive duration sync & 5-second buffer hold enabled!");
                } catch (Exception e) {
                    getLogger().warning("Server registration note: " + e.getMessage());
                }
            });
        } catch (Throwable t) {
            getLogger().warning("Could not hook DreamDisplaysServer (ensure DreamDisplays plugin is installed): " + t.getMessage());
        }
    }

    @Override
    public void onDisable() {
        getLogger().info("Disabling DreamDisplays-GDrive-PlayBack-Addon v1.0.1...");
        if (this.serverAddon != null) {
            try {
                this.serverAddon.onDisable();
            } catch (Throwable ignored) {}
            this.serverAddon = null;
        }
        try {
            GoogleDriveStreamProxy.getInstance().close();
        } catch (Throwable ignored) {}
    }
}
