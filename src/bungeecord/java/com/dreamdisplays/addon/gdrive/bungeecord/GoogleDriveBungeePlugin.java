package com.dreamdisplays.addon.gdrive.bungeecord;

import com.dreamdisplays.addon.gdrive.proxy.ProxyGoogleDriveMonitor;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;

/**
 * BungeeCord / Waterfall proxy companion plugin for DreamDisplays-GDrive-PlayBack-Addon v1.0.1.
 * Coordinates alongside DreamDisplaysProxy to observe and pre-validate Google Drive links across
 * network fullscreen sessions, watch parties, and cross-server display tokens.
 */
public final class GoogleDriveBungeePlugin extends Plugin implements Listener {

    private ProxyGoogleDriveMonitor monitor;

    @Override
    public void onEnable() {
        getLogger().info("Enabling DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (BungeeCord)...");
        this.monitor = new ProxyGoogleDriveMonitor(
                msg -> getLogger().info(msg),
                msg -> getLogger().warning(msg)
        );
        getProxy().registerChannel(ProxyGoogleDriveMonitor.PROXY_CHANNEL);
        getProxy().getPluginManager().registerListener(this, this);
        getLogger().info("DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (BungeeCord) ready on channel '"
                + ProxyGoogleDriveMonitor.PROXY_CHANNEL + "'.");
    }

    @Override
    public void onDisable() {
        getLogger().info("Disabling DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (BungeeCord)...");
        try {
            getProxy().getPluginManager().unregisterListeners(this);
        } catch (Throwable ignored) {}
        if (this.monitor != null) {
            this.monitor.shutdown();
            this.monitor = null;
        }
    }

    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        if (this.monitor == null || event == null) {
            return;
        }
        if (!ProxyGoogleDriveMonitor.PROXY_CHANNEL.equals(event.getTag())) {
            return;
        }
        String serverName = null;
        if (event.getSender() instanceof Server) {
            Server sender = (Server) event.getSender();
            if (sender.getInfo() != null) {
                serverName = sender.getInfo().getName();
            }
        }
        this.monitor.observeProxyMessage(serverName, event.getData());
    }
}
