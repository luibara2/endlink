package org.endstone.proxy.plugin;

import java.net.InetSocketAddress;

/**
 * What the proxy is about to tell a server-list ping, as Velocity's {@code ProxyPingEvent}.
 *
 * <p>Every field starts as the proxy's own value and may be changed; what is left when the last
 * {@link PingListener} returns is sent. The player count is the real count unless an addon changes it,
 * so an addon can show the whole network's total, hide the number, or fake a full server.</p>
 *
 * <p>Pings are answered on a network thread: a listener must not block, and a slow lookup belongs in a
 * cache the listener reads.</p>
 */
public final class PingEvent {
    private final InetSocketAddress address;
    private final boolean netherNet;
    private String motd;
    private String subMotd;
    private String gameType;
    private int protocol;
    private String version;
    private int onlinePlayers;
    private int maxPlayers;

    public PingEvent(InetSocketAddress address, boolean netherNet, String motd, String subMotd, String gameType,
                     int protocol, String version, int onlinePlayers, int maxPlayers) {
        this.address = address;
        this.netherNet = netherNet;
        this.motd = motd;
        this.subMotd = subMotd;
        this.gameType = gameType;
        this.protocol = protocol;
        this.version = version;
        this.onlinePlayers = onlinePlayers;
        this.maxPlayers = maxPlayers;
    }

    /** Who is asking, or null when the answer is not for one asker (a cached RakNet advertisement). */
    public InetSocketAddress address() {
        return address;
    }

    /** True when the ping came over NetherNet rather than RakNet. */
    public boolean viaNetherNet() {
        return netherNet;
    }

    /** The first line shown under the server name in the list. */
    public String motd() {
        return motd;
    }

    public void motd(String motd) {
        this.motd = motd == null ? "" : motd;
    }

    /** The second line (the world name in the Bedrock list). */
    public String subMotd() {
        return subMotd;
    }

    public void subMotd(String subMotd) {
        this.subMotd = subMotd == null ? "" : subMotd;
    }

    /** {@code Survival}, {@code Creative} or {@code Adventure}. */
    public String gameType() {
        return gameType;
    }

    public void gameType(String gameType) {
        this.gameType = gameType == null ? "Survival" : gameType;
    }

    /** The protocol number the list compares with the client's; a mismatch shows as incompatible. */
    public int protocol() {
        return protocol;
    }

    public void protocol(int protocol) {
        this.protocol = protocol;
    }

    /** The version text, for example {@code 1.26.65}. */
    public String version() {
        return version;
    }

    public void version(String version) {
        this.version = version == null ? "" : version;
    }

    public int onlinePlayers() {
        return onlinePlayers;
    }

    public void onlinePlayers(int onlinePlayers) {
        this.onlinePlayers = Math.max(0, onlinePlayers);
    }

    public int maxPlayers() {
        return maxPlayers;
    }

    public void maxPlayers(int maxPlayers) {
        this.maxPlayers = Math.max(0, maxPlayers);
    }
}
