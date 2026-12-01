package org.endstone.proxy.plugin;

import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

/**
 * One packet passing through the proxy.
 *
 * <p>Serverbound packets are in the client's protocol version, clientbound packets in the backend's;
 * both are seen before the proxy translates or rewrites them. A listener may change the packet's
 * fields or cancel it; a cancelled packet is dropped and later listeners still see it.</p>
 */
public final class PacketEvent {
    private final ProxyPlayer player;
    private final BedrockPacket packet;
    private final String backend;
    private boolean cancelled;

    public PacketEvent(ProxyPlayer player, BedrockPacket packet, String backend) {
        this.player = player;
        this.packet = packet;
        this.backend = backend;
    }

    public ProxyPlayer player() {
        return player;
    }

    public BedrockPacket packet() {
        return packet;
    }

    /** The backend the packet comes from or goes to. */
    public String backend() {
        return backend;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    public void cancel() {
        this.cancelled = true;
    }
}
