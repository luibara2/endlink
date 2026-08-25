package org.endstone.proxy.frontend;

import java.util.UUID;

/**
 * An account identity a frontend has already authenticated with its edition's authority.
 *
 * <p>Endlink trusts an in-process frontend to make this assertion. A frontend must not open a
 * connection until authentication has completed successfully.</p>
 *
 * @param accountId   the authority-issued, rename-stable account id
 * @param accountName the current canonical account name returned by the authority
 */
public record AuthenticatedFrontendIdentity(UUID accountId, String accountName) {
    public AuthenticatedFrontendIdentity {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId cannot be null");
        }
        if (accountName == null || accountName.isBlank()) {
            throw new IllegalArgumentException("accountName cannot be blank");
        }
        accountName = accountName.trim();
        if (accountName.length() > 64 || accountName.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("accountName must be at most 64 characters without control characters");
        }
    }
}
