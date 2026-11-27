package com.velocitypowered.api.event.connection;

import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.ChannelMessageSource;

public final class PluginMessageEvent {
    public ChannelIdentifier getIdentifier() { return null; }
    public ChannelMessageSource getSource() { return null; }
    public byte[] getData() { return null; }
}
