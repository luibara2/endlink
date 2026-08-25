package org.endstone.proxy.verification;

import org.endstone.proxy.auth.AuthData;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * @param principal the authority-qualified principal from
 *                  {@link org.endstone.proxy.auth.AuthData#principalId()}. A backend verifier cannot
 *                  identify a player by XUID alone: a direct frontend deliberately has none, and its
 *                  identity lives entirely in this value. See
 *                  {@code docs/adr/0001-disjoint-account-principals.md} in the ViaEndlink rewrite
 */
public record PendingJoin(
        String xuid,
        String uuid,
        String principal,
        String name,
        String backendName,
        String clientIp,
        int clientPort,
        long expiresAtMillis
) {
    public static PendingJoin from(
            AuthData authData,
            String backendName,
            SocketAddress clientAddress,
            long expiresAtMillis
    ) {
        String clientIp = "";
        int clientPort = 0;
        if (clientAddress instanceof InetSocketAddress inetAddress) {
            clientIp = inetAddress.getAddress() != null
                    ? inetAddress.getAddress().getHostAddress()
                    : inetAddress.getHostString();
            clientPort = Math.max(0, inetAddress.getPort());
        }
        return new PendingJoin(
                authData.xuid(),
                authData.identity().toString(),
                authData.principalId(),
                authData.displayName(),
                backendName,
                clientIp,
                clientPort,
                expiresAtMillis
        );
    }
}
