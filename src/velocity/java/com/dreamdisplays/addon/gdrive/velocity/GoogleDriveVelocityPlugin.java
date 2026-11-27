package com.dreamdisplays.addon.gdrive.velocity;

import com.dreamdisplays.addon.gdrive.proxy.ProxyGoogleDriveMonitor;
import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import org.slf4j.Logger;

/**
 * Velocity proxy companion plugin for DreamDisplays-GDrive-PlayBack-Addon v1.0.1.
 * Coordinates alongside DreamDisplaysProxy to observe and pre-validate Google Drive links across
 * network fullscreen sessions, watch parties, and cross-server display tokens.
 */
@Plugin(
        id = "dreamdisplays-gdrive-playback-addon",
        name = "DreamDisplays-GDrive-PlayBack-Addon",
        version = "1.0.1",
        description = "Google Drive playback companion addon for DreamDisplays Velocity proxy networks.",
        url = "https://github.com/arnodoelinger/dreamdisplays",
        authors = { "Elite Engineer" },
        dependencies = { @Dependency(id = "dreamdisplays-proxy") }
)
public final class GoogleDriveVelocityPlugin {

    private final ProxyServer proxyServer;
    private final Logger logger;
    private final MinecraftChannelIdentifier channel;
    private ProxyGoogleDriveMonitor monitor;

    @Inject
    public GoogleDriveVelocityPlugin(ProxyServer proxyServer, Logger logger) {
        this.proxyServer = proxyServer;
        this.logger = logger;
        this.channel = MinecraftChannelIdentifier.from(ProxyGoogleDriveMonitor.PROXY_CHANNEL);
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        logger.info("Enabling DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (Velocity)...");
        this.monitor = new ProxyGoogleDriveMonitor(logger::info, logger::warn);
        proxyServer.getChannelRegistrar().register(this.channel);
        logger.info("DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (Velocity) ready on channel '{}'.",
                ProxyGoogleDriveMonitor.PROXY_CHANNEL);
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        logger.info("Disabling DreamDisplays-GDrive-PlayBack-Addon v1.0.1 (Velocity)...");
        if (this.monitor != null) {
            this.monitor.shutdown();
            this.monitor = null;
        }
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (this.monitor == null || event == null) {
            return;
        }
        if (event.getIdentifier() == null || !ProxyGoogleDriveMonitor.PROXY_CHANNEL.equals(event.getIdentifier().getId())) {
            return;
        }
        String serverName = null;
        if (event.getSource() instanceof ServerConnection) {
            ServerConnection conn = (ServerConnection) event.getSource();
            if (conn.getServerInfo() != null) {
                serverName = conn.getServerInfo().getName();
            }
        }
        this.monitor.observeProxyMessage(serverName, event.getData());
    }
}
