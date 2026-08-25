package org.endstone.proxy.listener;

import org.endstone.proxy.frontend.AuthenticatedFrontendIdentity;
import org.endstone.proxy.frontend.FrontendDescriptor;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** Stable Bedrock-facing identity fields derived from an authenticated frontend account. */
record FrontendIdentityData(String displayName, String xuid, UUID deviceId, long clientRandomId) {
    private static final String DOMAIN = "org.endstone.proxy.frontend.identity.v1";
    private static final int MAX_BACKEND_NAME_LENGTH = 64;

    static FrontendIdentityData derive(
            FrontendDescriptor descriptor,
            AuthenticatedFrontendIdentity identity
    ) {
        byte[] xuidHash = digest("xuid", descriptor.id(), identity.accountId());
        long xuidBits = ByteBuffer.wrap(xuidHash).getLong();
        if (xuidBits == 0) {
            xuidBits = 1;
        }

        byte[] deviceHash = digest("device", descriptor.id(), identity.accountId());
        ByteBuffer deviceBytes = ByteBuffer.wrap(deviceHash);
        long deviceMost = deviceBytes.getLong();
        long deviceLeast = deviceBytes.getLong();
        // RFC 9562 version 8 is explicitly reserved for application-defined UUIDs.
        deviceMost = (deviceMost & 0xffffffffffff0fffL) | 0x0000000000008000L;
        deviceLeast = (deviceLeast & 0x3fffffffffffffffL) | 0x8000000000000000L;

        long clientRandomId = ByteBuffer.wrap(digest("client-random", descriptor.id(), identity.accountId()))
                .getLong();
        if (clientRandomId == 0) {
            clientRandomId = 1;
        }

        String displayName = descriptor.namePrefix() + identity.accountName();
        if (displayName.length() > MAX_BACKEND_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "namePrefix and accountName must total at most " + MAX_BACKEND_NAME_LENGTH + " characters"
            );
        }

        return new FrontendIdentityData(
                displayName,
                Long.toUnsignedString(xuidBits),
                new UUID(deviceMost, deviceLeast),
                clientRandomId
        );
    }

    private static byte[] digest(String purpose, String frontendId, UUID accountId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, DOMAIN);
            update(digest, purpose);
            update(digest, frontendId);
            digest.update(ByteBuffer.allocate(16)
                    .putLong(accountId.getMostSignificantBits())
                    .putLong(accountId.getLeastSignificantBits())
                    .array());
            return digest.digest();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void update(MessageDigest digest, String value) {
        digest.update(value.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }
}
