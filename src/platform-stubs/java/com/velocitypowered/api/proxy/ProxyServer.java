package com.velocitypowered.api.proxy;

import com.velocitypowered.api.proxy.messages.ChannelRegistrar;

public interface ProxyServer {
    ChannelRegistrar getChannelRegistrar();
}
