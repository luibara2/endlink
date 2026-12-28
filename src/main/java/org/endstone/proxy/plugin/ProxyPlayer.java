package org.endstone.proxy.plugin;

import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

import java.util.Optional;
import java.util.UUID;

/**
 * A player connected to the proxy, as an addon sees them.
 *
 * <p>Handles are stable for the whole connection: the same object is handed to every listener and
 * returned by {@link PluginRuntime#player(String)}, so an addon may use it as a map key. After the
 * player leaves, {@link #isConnected()} turns false and every send becomes a no-op.</p>
 *
 * <p>All methods are safe to call from any thread.</p>
 */
public interface ProxyPlayer {

    String name();

    /** The Xbox XUID, or empty for a non-Xbox frontend. */
    String xuid();

    UUID identity();

    default boolean isBridged() {
        return false;
    }

    /** The client's remote address as text. */
    String address();

    /** The backend the player is on now, or empty while still connecting. */
    Optional<String> backend();

    boolean isConnected();

    /** True once the player has a world loaded; before that nothing can be sent to them. */
    boolean isInGame();

    /** True while the proxy is moving the player between backends. */
    boolean isSwitching();

    /** Whether the player is a proxy administrator. */
    boolean isAdmin();

    /** The last position the client reported, or {@link Vector3f#ZERO} before the first report. */
    Vector3f position();

    /** Pitch, yaw and head yaw the client last reported, in that order. */
    Vector3f rotation();

    void sendMessage(String message);

    void sendActionBar(String message);

    /** Shows a title; times are in ticks. A null or empty subtitle shows the title alone. */
    void sendTitle(String title, String subtitle, int fadeInTicks, int stayTicks, int fadeOutTicks);

    void clearTitle();

    /** Plays a sound (for example {@code note.pling} or {@code random.orb}) at the player's position. */
    void playSound(String sound, float volume, float pitch);

    /**
     * Sends a packet straight to the client, in the client's protocol version.
     *
     * <p>Entity runtime ids in such a packet are the client's ids, not the backend's.</p>
     */
    void sendPacket(BedrockPacket packet);

    /**
     * Sends a packet to the player's current backend, in the backend's protocol version.
     *
     * @return false when the player has no live backend
     */
    boolean sendPacketToBackend(BedrockPacket packet);

    /**
     * Moves the player to another backend, with the same retries as {@code /send}.
     *
     * @return false if the backend is unknown, the player is not in game, already there, or a
     *         switch is already running
     */
    boolean connect(String backend);

    void disconnect(String reason);
}
