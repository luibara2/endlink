package org.endstone.proxy.listener;

import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;
import org.cloudburstmc.protocol.bedrock.packet.SubClientLoginPacket;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.endstone.proxy.auth.ClientLogin;
import org.endstone.proxy.auth.ClientLoginAuthenticator;
import org.endstone.proxy.auth.OfflineLoginForge;
import org.endstone.proxy.backend.BackendConnector;
import org.endstone.proxy.backend.BackendDirectory;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.config.BackendConfig;
import org.endstone.proxy.crypto.BedrockCrypto;
import org.endstone.proxy.login.LoginGate;
import org.endstone.proxy.palette.BackendPaletteStore;
import org.endstone.proxy.plugin.LoginAttempt;
import org.endstone.proxy.plugin.PlayerJoin;
import org.endstone.proxy.protocol.IdentityTranslator898;
import org.endstone.proxy.resource.BackendPackCache;
import org.endstone.proxy.resource.ProxyResourcePackRegistry;
import org.endstone.proxy.session.ConnectedPlayerRegistry;
import org.endstone.proxy.session.ProxySessionProfile;

import java.security.KeyPair;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

final class SplitScreenLogin implements BedrockPacketHandler {

    record Services(
            boolean enabled,
            ClientLoginAuthenticator authenticator,
            OfflineLoginForge offlineLoginForge,
            BackendConnector backendConnector,
            Supplier<BackendDirectory> backendDirectory,
            ConnectedPlayerRegistry connectedPlayers,
            Runnable playerCountChanged,
            LoginGate loginGate,
            ProxyResourcePackRegistry resourcePackRegistry,
            BackendPaletteStore backendPaletteStore,
            BackendPackCache backendPackCache
    ) {
    }

    private final ListenerSession session;
    private final ListenerSession host;
    private final Services services;

    SplitScreenLogin(ListenerSession session, ListenerSession host, Services services) {
        this.session = session;
        this.host = host;
        this.services = services;
    }

    @Override
    public PacketSignal handlePacket(BedrockPacket packet) {
        if (packet instanceof SubClientLoginPacket login && session.proxyConnection() == null) {
            try {
                join(login);
            } catch (RuntimeException exception) {
                exception.printStackTrace();
                if (session.isConnected()) {
                    refuse("joining failed: " + rootMessage(exception), "Unable to join");
                }
            }
        }
        return PacketSignal.HANDLED;
    }

    private void join(SubClientLoginPacket packet) {
        if (!services.enabled()) {
            PlayStatusPacket status = new PlayStatusPacket();
            status.setStatus(PlayStatusPacket.Status.FAILED_SERVER_FULL_SUB_CLIENT);
            session.sendPacketImmediately(status);
            System.out.printf("Refused a split screen player from %s: split screen is turned off.%n",
                    session.getSocketAddress());
            return;
        }
        ProxyConnection hostConnection = host == null ? null : host.proxyConnection();
        BackendDirectory directory = services.backendDirectory().get();
        BackendConfig target = hostConnection == null || directory == null
                || !hostConnection.hasClientJoinedWorld() || hostConnection.backendName() == null
                ? null
                : directory.find(hostConnection.backendName()).orElse(null);
        if (target == null) {
            refuse("the first player has not finished joining",
                    "Wait until the first player is in the world, then try again");
            return;
        }

        ClientLogin clientLogin;
        try {
            LoginPacket login = new LoginPacket();
            login.setProtocolVersion(session.clientCodec().getProtocolVersion());
            login.setAuthPayload(packet.getAuthPayload());
            login.setClientJwt(packet.getClientJwt());
            clientLogin = services.authenticator().authenticate(login);
        } catch (RuntimeException exception) {
            refuse("authentication failed with auth type "
                            + (packet.getAuthPayload() == null ? "none" : packet.getAuthPayload().getAuthType())
                            + ": " + rootMessage(exception),
                    "Split screen players must be signed in to Xbox Live");
            return;
        }
        inheritMissing(clientLogin, hostConnection.clientLogin());

        KeyPair keyPair = BedrockCrypto.createKeyPair();
        ProxyConnection connection = new ProxyConnection(
                session,
                new ProxySessionProfile(
                        session.clientCodec(),
                        session.clientCodec(),
                        session.clientCodec(),
                        IdentityTranslator898.INSTANCE
                ),
                clientLogin,
                keyPair,
                services.offlineLoginForge().forge(keyPair, clientLogin),
                services.resourcePackRegistry(),
                services.backendPaletteStore(),
                services.backendPackCache()
        );

        String name = clientLogin.authData().displayName();
        String xuid = clientLogin.authData().xuid();
        Optional<String> refusal = services.loginGate().refusal(new LoginAttempt(
                name, xuid, String.valueOf(connection.clientAddress()), clientLogin.gameVersion(), false));
        if (refusal.isPresent()) {
            refuse(name + " was refused at login: " + refusal.get().replace('\n', ' '), refusal.get());
            return;
        }
        ConnectedPlayerRegistry.RegistrationResult registration = services.connectedPlayers().register(connection);
        if (registration == ConnectedPlayerRegistry.RegistrationResult.FULL) {
            refuse("the proxy is full", "Proxy is full");
            return;
        }
        if (registration == ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_NAME
                || registration == ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_XUID
                || registration == ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_IDENTITY) {
            refuse(name + " is already connected", "This account is already connected to the proxy");
            return;
        }
        connection.joinSplitScreen(hostConnection);
        session.setProxyConnection(connection);
        services.playerCountChanged().run();
        System.out.printf("Player %s (XUID %s) joined the proxy from %s as a split screen player of %s.%n",
                name, xuid, connection.clientAddress(), hostConnection.clientLogin().authData().displayName());
        services.loginGate().joined(new PlayerJoin(
                name,
                xuid,
                clientLogin.authData().identity(),
                String.valueOf(connection.clientAddress()),
                clientLogin.gameVersion(),
                session.clientCodec().getProtocolVersion(),
                false,
                clientLogin.skinData()
        ));
        try {
            services.backendConnector().connect(connection, target);
        } catch (Exception exception) {
            System.out.printf("Split screen player %s could not join %s: %s%n",
                    name, target.name(), rootMessage(exception));
            if (session.isConnected()) {
                session.disconnect("Unable to connect to backend server");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void inheritMissing(ClientLogin guest, ClientLogin first) {
        for (String key : List.of("LanguageCode", "ServerAddress", "GameVersion")) {
            Object value = first.skinData().get(key);
            Object own = guest.skinData().get(key);
            if (value != null && (own == null || own.toString().isBlank())) {
                guest.skinData().put(key, value);
            }
        }
    }

    private void refuse(String logged, String shown) {
        System.out.printf("Refused a split screen player from %s: %s.%n", session.getSocketAddress(), logged);
        session.disconnect(shown);
    }

    private static String rootMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage();
    }
}
