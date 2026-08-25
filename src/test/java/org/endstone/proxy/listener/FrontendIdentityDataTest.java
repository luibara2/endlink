package org.endstone.proxy.listener;

import org.endstone.proxy.frontend.AuthenticatedFrontendIdentity;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

final class FrontendIdentityDataTest {
    private static final UUID ACCOUNT_ID = UUID.fromString("12345678-1234-5678-9abc-def012345678");

    @Test
    void backendIdentityIsStableAcrossAccountRenames() {
        FrontendDescriptor descriptor = descriptor("java");

        FrontendIdentityData beforeRename = FrontendIdentityData.derive(
                descriptor,
                new AuthenticatedFrontendIdentity(ACCOUNT_ID, "OldName")
        );
        FrontendIdentityData afterRename = FrontendIdentityData.derive(
                descriptor,
                new AuthenticatedFrontendIdentity(ACCOUNT_ID, "NewName")
        );

        assertEquals(beforeRename.principalId(), afterRename.principalId());
        assertEquals(beforeRename.deviceId(), afterRename.deviceId());
        assertEquals(beforeRename.clientRandomId(), afterRename.clientRandomId());
        assertEquals("*OldName", beforeRename.displayName());
        assertEquals("*NewName", afterRename.displayName());
        assertEquals(
                "direct-frontend:java:12345678-1234-5678-9abc-def012345678",
                beforeRename.principalId()
        );
        assertEquals(UUID.fromString("3de1f051-fb99-8958-ad7b-8056ab5e9c84"), beforeRename.deviceId());
        assertEquals(2292219967685525614L, beforeRename.clientRandomId());
    }

    @Test
    void frontendNamespaceSeparatesOtherwiseIdenticalAccounts() {
        AuthenticatedFrontendIdentity identity = new AuthenticatedFrontendIdentity(ACCOUNT_ID, "Player");

        FrontendIdentityData javaIdentity = FrontendIdentityData.derive(descriptor("java"), identity);
        FrontendIdentityData anotherIdentity = FrontendIdentityData.derive(descriptor("another"), identity);

        assertNotEquals(javaIdentity.principalId(), anotherIdentity.principalId());
        assertNotEquals(javaIdentity.deviceId(), anotherIdentity.deviceId());
    }

    private static FrontendDescriptor descriptor(String id) {
        return new FrontendDescriptor(id, CanonicalProtocol.V1_26_40, "*");
    }
}
