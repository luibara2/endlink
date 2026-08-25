package org.endstone.proxy.auth;

import java.util.UUID;
import java.util.regex.Pattern;

/** Authenticated account data with an internal principal kept separate from Xbox claims. */
public record AuthData(String displayName, UUID identity, String xuid, String principalId) {
    private static final Pattern DIRECT_FRONTEND_PRINCIPAL = Pattern.compile(
            "direct-frontend:[a-z0-9][a-z0-9._-]{0,63}:"
                    + "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
    );

    /** Builds the ordinary Bedrock form whose authority-qualified principal is its genuine XUID. */
    public AuthData(String displayName, UUID identity, String xuid) {
        this(displayName, identity, xuid, xboxPrincipalId(xuid));
    }

    public AuthData {
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName cannot be blank");
        }
        if (identity == null) {
            throw new IllegalArgumentException("identity cannot be null");
        }
        if (xuid == null) {
            throw new IllegalArgumentException("xuid cannot be null");
        }
        if (principalId == null || principalId.isBlank() || !principalId.equals(principalId.trim())
                || principalId.length() > 255 || principalId.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
                    "principalId must be 1-255 non-control characters without surrounding whitespace"
            );
        }
        if (xuid.isEmpty()) {
            if (!DIRECT_FRONTEND_PRINCIPAL.matcher(principalId).matches()) {
                throw new IllegalArgumentException("an account without an XUID requires a direct-frontend principal");
            }
            if (!principalId.endsWith(":" + identity)) {
                throw new IllegalArgumentException("a direct-frontend principal must contain the authenticated identity");
            }
        } else {
            if (xuid.isBlank()) {
                throw new IllegalArgumentException("xuid must be empty or non-blank");
            }
            if (!principalId.equals(xboxPrincipalId(xuid))) {
                throw new IllegalArgumentException("an Xbox account principal must be derived from its XUID");
            }
        }
    }

    /** The stable value used by operator authorization rules. */
    public String authorizationId() {
        return xuid.isEmpty() ? principalId : xuid;
    }

    private static String xboxPrincipalId(String xuid) {
        if (xuid == null || xuid.isBlank()) {
            throw new IllegalArgumentException("xuid cannot be blank for an Xbox principal");
        }
        return "xbox-live:" + xuid;
    }
}
