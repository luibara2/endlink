package org.endstone.proxy.frontend;

import org.endstone.proxy.protocol.CanonicalProtocol;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class FrontendApiTest {
    @Test
    void descriptorsUseStableLowercaseNamespaces() {
        FrontendDescriptor descriptor = new FrontendDescriptor(
                "java",
                CanonicalProtocol.V1_26_40,
                "*"
        );

        assertEquals("java", descriptor.id());
        assertEquals("*", descriptor.namePrefix());
        assertThrows(IllegalArgumentException.class, () -> new FrontendDescriptor(
                "Java",
                CanonicalProtocol.V1_26_40,
                "*"
        ));
    }

    @Test
    void openRequestsNormalizeOptionalClientFacts() {
        AuthenticatedFrontendIdentity identity = new AuthenticatedFrontendIdentity(
                UUID.fromString("12345678-1234-5678-9abc-def012345678"),
                " Player "
        );

        FrontendOpenRequest request = new FrontendOpenRequest(
                identity,
                InetSocketAddress.createUnresolved("client.example", 25565),
                null,
                " "
        );

        assertEquals("Player", request.identity().accountName());
        assertEquals("", request.virtualHost());
        assertEquals("en_US", request.locale());
    }

    @Test
    void controlCharactersAreRejectedAtTheApiBoundary() {
        assertThrows(IllegalArgumentException.class, () -> new AuthenticatedFrontendIdentity(
                UUID.randomUUID(),
                "Player\nInjected"
        ));
        assertThrows(IllegalArgumentException.class, () -> new FrontendDescriptor(
                "java",
                CanonicalProtocol.V1_26_40,
                "*\n"
        ));
    }
}
