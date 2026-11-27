package net.md_5.bungee.api.plugin;

import net.md_5.bungee.api.ProxyServer;

import java.util.logging.Logger;

public class Plugin {
    public void onLoad() {}
    public void onEnable() {}
    public void onDisable() {}
    public ProxyServer getProxy() {
        return null;
    }
    public Logger getLogger() {
        return Logger.getLogger("BungeePlugin");
    }
}
