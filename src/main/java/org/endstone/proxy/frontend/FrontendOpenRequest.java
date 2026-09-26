package org.endstone.proxy.frontend;

import java.net.InetSocketAddress;

/**
 * The authenticated, connection-specific facts Endlink needs to admit a direct frontend player.
 *
 * @param identity      authority-verified account identity
 * @param clientAddress the player's real remote endpoint, not an internal proxy address
 * @param virtualHost   host and optional port the player selected, for forced-host routing
 * @param locale        client locale, or blank to use {@code en_US}
 * @param skin          what the player looks like to Bedrock players, or null for a plain one
 */
public record FrontendOpenRequest(
        AuthenticatedFrontendIdentity identity,
        InetSocketAddress clientAddress,
        String virtualHost,
        String locale,
        FrontendSkin skin
) {
    /** A player with no skin of their own, who joins in a plain generated one. */
    public FrontendOpenRequest(
            AuthenticatedFrontendIdentity identity,
            InetSocketAddress clientAddress,
            String virtualHost,
            String locale
    ) {
        this(identity, clientAddress, virtualHost, locale, null);
    }

    public FrontendOpenRequest {
        if (identity == null) {
            throw new IllegalArgumentException("identity cannot be null");
        }
        if (clientAddress == null) {
            throw new IllegalArgumentException("clientAddress cannot be null");
        }
        virtualHost = virtualHost == null ? "" : virtualHost.trim();
        if (virtualHost.length() > 255 || virtualHost.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("virtualHost must be at most 255 characters without control characters");
        }
        locale = locale == null || locale.isBlank() ? "en_US" : locale.trim();
        if (locale.length() > 32 || locale.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("locale must be at most 32 characters without control characters");
        }
    }
}
