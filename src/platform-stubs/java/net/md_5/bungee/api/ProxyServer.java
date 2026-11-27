package net.md_5.bungee.api;

import net.md_5.bungee.api.plugin.PluginManager;

public abstract class ProxyServer {
    public abstract void registerChannel(String channel);
    public abstract PluginManager getPluginManager();
}
