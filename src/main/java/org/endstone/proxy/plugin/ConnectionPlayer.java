package org.endstone.proxy.plugin;

import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlaySoundPacket;
import org.cloudburstmc.protocol.bedrock.packet.SetTitlePacket;
import org.endstone.proxy.auth.AuthData;
import org.endstone.proxy.backend.BackendSession;
import org.endstone.proxy.backend.BackendSwitcher;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.config.BackendConfig;

import java.util.Optional;
import java.util.UUID;

public final class ConnectionPlayer implements ProxyPlayer {
    private final ProxyConnection connection;
    private boolean joinAnnounced;
    private boolean leaveAnnounced;

    public ConnectionPlayer(ProxyConnection connection) {
        this.connection = connection;
    }

    private AuthData auth() {
        return connection.clientLogin().authData();
    }

    synchronized boolean markJoinAnnounced() {
        if (joinAnnounced || leaveAnnounced) {
            return false;
        }
        joinAnnounced = true;
        return true;
    }

    synchronized boolean joinAnnounced() {
        return joinAnnounced && !leaveAnnounced;
    }

    synchronized boolean markLeaveAnnounced() {
        if (!joinAnnounced || leaveAnnounced) {
            leaveAnnounced = true;
            return false;
        }
        leaveAnnounced = true;
        return true;
    }

    @Override
    public String name() {
        return auth().displayName();
    }

    @Override
    public boolean isBridged() {
        return connection.clientLogin().isJavaEdition();
    }

    @Override
    public String xuid() {
        String xuid = auth().xuid();
        return xuid == null ? "" : xuid;
    }

    @Override
    public UUID identity() {
        return auth().identity();
    }

    @Override
    public String address() {
        return String.valueOf(connection.clientAddress());
    }

    @Override
    public Optional<String> backend() {
        return Optional.ofNullable(connection.backendName());
    }

    @Override
    public boolean isConnected() {
        return connection.clientSession() != null && connection.clientSession().isConnected();
    }

    @Override
    public boolean isInGame() {
        return isConnected() && connection.hasClientJoinedWorld();
    }

    @Override
    public boolean isSwitching() {
        return connection.isSwitchingBackend() || connection.isFailingOver();
    }

    @Override
    public boolean isAdmin() {
        PluginHooks.Services services = PluginHooks.services();
        return services != null && services.permissions().isAdmin(auth().authorizationId(), auth().displayName());
    }

    @Override
    public Vector3f position() {
        return connection.lastClientPosition();
    }

    @Override
    public Vector3f rotation() {
        return connection.lastClientRotation();
    }

    @Override
    public void sendMessage(String message) {
        BackendSwitcher.sendMessage(connection, message);
    }

    @Override
    public void sendActionBar(String message) {
        sendPacket(title(SetTitlePacket.Type.ACTIONBAR, message, 0, 0, 0));
    }

    @Override
    public void sendTitle(String title, String subtitle, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        sendPacket(title(SetTitlePacket.Type.TIMES, "", fadeInTicks, stayTicks, fadeOutTicks));
        if (subtitle != null && !subtitle.isEmpty()) {
            sendPacket(title(SetTitlePacket.Type.SUBTITLE, subtitle, fadeInTicks, stayTicks, fadeOutTicks));
        }
        sendPacket(title(SetTitlePacket.Type.TITLE, title == null ? "" : title, fadeInTicks, stayTicks, fadeOutTicks));
    }

    @Override
    public void clearTitle() {
        sendPacket(title(SetTitlePacket.Type.CLEAR, "", 0, 0, 0));
    }

    private static SetTitlePacket title(SetTitlePacket.Type type, String text, int fadeIn, int stay, int fadeOut) {
        SetTitlePacket packet = new SetTitlePacket();
        packet.setType(type);
        packet.setText(text == null ? "" : text);
        packet.setFadeInTime(fadeIn);
        packet.setStayTime(stay);
        packet.setFadeOutTime(fadeOut);
        packet.setXuid("");
        packet.setPlatformOnlineId("");
        packet.setFilteredTitleText("");
        return packet;
    }

    @Override
    public void playSound(String sound, float volume, float pitch) {
        PlaySoundPacket packet = new PlaySoundPacket();
        packet.setSound(sound);
        packet.setPosition(connection.lastClientPosition());
        packet.setVolume(volume);
        packet.setPitch(pitch);
        sendPacket(packet);
    }

    @Override
    public void sendPacket(BedrockPacket packet) {
        if (packet == null || !isInGame()) {
            return;
        }
        connection.clientSession().sendPacket(packet);
    }

    @Override
    public boolean sendPacketToBackend(BedrockPacket packet) {
        BackendSession backend = connection.backend();
        if (packet == null || backend == null || !backend.isConnected()) {
            return false;
        }
        backend.sendPacket(packet);
        return true;
    }

    @Override
    public boolean connect(String backendName) {
        PluginHooks.Services services = PluginHooks.services();
        if (services == null || backendName == null || !isInGame()) {
            return false;
        }
        BackendConfig target = services.directory().find(backendName).orElse(null);
        if (target == null || target.name().equalsIgnoreCase(String.valueOf(connection.backendName()))) {
            return false;
        }
        return services.switcher().switchBackend(connection, target);
    }

    @Override
    public void disconnect(String reason) {
        if (isConnected()) {
            connection.clientSession().disconnect(reason == null ? "" : reason);
        }
    }

    @Override
    public String toString() {
        return "ProxyPlayer[" + name() + "]";
    }
}
