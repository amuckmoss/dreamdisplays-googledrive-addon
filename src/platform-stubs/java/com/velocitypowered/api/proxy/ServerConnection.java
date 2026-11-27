package com.velocitypowered.api.proxy;

import com.velocitypowered.api.proxy.messages.ChannelMessageSource;
import com.velocitypowered.api.proxy.server.ServerInfo;

public interface ServerConnection extends ChannelMessageSource {
    ServerInfo getServerInfo();
}
