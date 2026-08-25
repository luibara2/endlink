package org.endstone.proxy.session;

import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.endstone.proxy.auth.AuthData;
import org.endstone.proxy.auth.ClientLogin;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.crypto.BedrockCrypto;
import org.jose4j.json.internal.json_simple.JSONObject;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ConnectedPlayerRegistryTest {
    @Test
    void genuineXuidKeepsItsLegacyAuthorizationValueAndQualifiedPrincipal() {
        AuthData authData = new AuthData("Steve", UUID.randomUUID(), "1234567812345678");

        assertEquals("1234567812345678", authData.authorizationId());
        assertEquals("xbox-live:1234567812345678", authData.principalId());
        assertThrows(IllegalArgumentException.class, () ->
                new AuthData("Player", UUID.randomUUID(), ""));
        assertThrows(IllegalArgumentException.class, () -> new AuthData(
                "Player",
                UUID.randomUUID(),
                "",
                "xbox-live:1234567812345678"
        ));
        assertThrows(IllegalArgumentException.class, () -> new AuthData(
                "Player",
                UUID.fromString("12345678-1234-5678-9abc-def012345678"),
                "",
                "direct-frontend:java:aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
        ));
        assertThrows(IllegalArgumentException.class, () -> new AuthData(
                "Player",
                UUID.fromString("12345678-1234-5678-9abc-def012345678"),
                " ",
                "direct-frontend:java:12345678-1234-5678-9abc-def012345678"
        ));
    }

    @Test
    void acceptsMultipleDifferentAuthenticatedPlayers() {
        ConnectedPlayerRegistry registry = new ConnectedPlayerRegistry(2);

        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.ACCEPTED,
                registry.register(connection("Steve", "111"))
        );
        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.ACCEPTED,
                registry.register(connection("Alex", "222"))
        );
        assertEquals(2, registry.size());
    }

    @Test
    void rejectsDuplicatePrincipalUntilOriginalConnectionUnregisters() {
        ConnectedPlayerRegistry registry = new ConnectedPlayerRegistry(2);
        ProxyConnection first = connection("Steve", "111");

        assertEquals(ConnectedPlayerRegistry.RegistrationResult.ACCEPTED, registry.register(first));
        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_XUID,
                registry.register(connection("OtherSteve", "111"))
        );

        registry.unregister(first);

        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.ACCEPTED,
                registry.register(connection("OtherSteve", "111"))
        );
    }

    @Test
    void directFrontendPrincipalIsDisjointFromEveryGenuineXuid() {
        ConnectedPlayerRegistry registry = new ConnectedPlayerRegistry(3);
        ProxyConnection direct = connection(new AuthData(
                "*Steve",
                UUID.fromString("12345678-1234-5678-9abc-def012345678"),
                "",
                "direct-frontend:java:12345678-1234-5678-9abc-def012345678"
        ));

        assertEquals(ConnectedPlayerRegistry.RegistrationResult.ACCEPTED, registry.register(direct));
        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.ACCEPTED,
                registry.register(connection("BedrockSteve", "1234567812345678"))
        );
        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_IDENTITY,
                registry.register(connection(new AuthData(
                        "*RenamedSteve",
                        UUID.fromString("12345678-1234-5678-9abc-def012345678"),
                        "",
                        "direct-frontend:java:12345678-1234-5678-9abc-def012345678"
                )))
        );
        assertEquals("", registry.xuidByName("*Steve"));
    }

    @Test
    void rejectsDuplicateNameCaseInsensitivelyUntilOriginalConnectionUnregisters() {
        ConnectedPlayerRegistry registry = new ConnectedPlayerRegistry(2);
        ProxyConnection first = connection("*Steve", "111");

        assertEquals(ConnectedPlayerRegistry.RegistrationResult.ACCEPTED, registry.register(first));
        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.DUPLICATE_NAME,
                registry.register(connection("*sTeVe", "222"))
        );

        registry.unregister(first);

        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.ACCEPTED,
                registry.register(connection("*sTeVe", "222"))
        );
    }

    @Test
    void rejectsNewPlayersWhenFull() {
        ConnectedPlayerRegistry registry = new ConnectedPlayerRegistry(1);

        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.ACCEPTED,
                registry.register(connection("Steve", "111"))
        );
        assertEquals(
                ConnectedPlayerRegistry.RegistrationResult.FULL,
                registry.register(connection("Alex", "222"))
        );
    }

    private static ProxyConnection connection(String name, String xuid) {
        return connection(new AuthData(name, UUID.randomUUID(), xuid));
    }

    private static ProxyConnection connection(AuthData authData) {
        KeyPair keyPair = BedrockCrypto.createKeyPair();
        ClientLogin login = new ClientLogin(
                authData,
                new JSONObject(),
                keyPair.getPublic()
        );
        return new ProxyConnection(null, null, login, keyPair, new LoginPacket(), null);
    }
}
