package org.endstone.proxy.verification;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class BackendVerificationServerTest {
    @Test
    void returnsAuthenticatedIdentityAndRealClientEndpoint() {
        PendingJoin pendingJoin = new PendingJoin(
                "2535459084817261",
                "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
                "xbox-live:2535459084817261",
                "Player One",
                "skygen",
                "2001:db8::42",
                42123,
                123456L
        );

        assertEquals(
                "{\"status\":\"ok\","
                        + "\"xuid\":\"2535459084817261\","
                        + "\"uuid\":\"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee\","
                        + "\"principal\":\"xbox-live:2535459084817261\","
                        + "\"name\":\"Player One\","
                        + "\"backend\":\"skygen\","
                        + "\"real_ip\":\"2001:db8::42\","
                        + "\"real_port\":42123}",
                BackendVerificationServer.verificationResponse(pendingJoin)
        );
    }

    @Test
    void carriesTheDirectPrincipalThatStandsInForAMissingXuid() {
        // A direct frontend has no XUID at all, so the principal is the only identity in the
        // response. A verifier has to be able to tell that apart from a proxy that simply lost one.
        PendingJoin pendingJoin = new PendingJoin(
                "",
                "12345678-1234-5678-9abc-def012345678",
                "direct-frontend:java:12345678-1234-5678-9abc-def012345678",
                "_Player",
                "hub",
                "10.10.0.10",
                49775,
                123456L
        );

        assertEquals(
                "{\"status\":\"ok\","
                        + "\"xuid\":\"\","
                        + "\"uuid\":\"12345678-1234-5678-9abc-def012345678\","
                        + "\"principal\":\"direct-frontend:java:12345678-1234-5678-9abc-def012345678\","
                        + "\"name\":\"_Player\","
                        + "\"backend\":\"hub\","
                        + "\"real_ip\":\"10.10.0.10\","
                        + "\"real_port\":49775}",
                BackendVerificationServer.verificationResponse(pendingJoin)
        );
    }
}
