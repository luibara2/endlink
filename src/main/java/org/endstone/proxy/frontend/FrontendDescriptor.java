package org.endstone.proxy.frontend;

import org.endstone.proxy.protocol.CanonicalProtocol;

import java.util.regex.Pattern;

/**
 * Declares one in-process client frontend.
 *
 * @param id                stable lowercase namespace used when deriving backend identities
 * @param canonicalProtocol the Bedrock packet model exchanged with Endlink
 * @param namePrefix        visible prefix applied after authentication, such as {@code *}
 */
public record FrontendDescriptor(
        String id,
        CanonicalProtocol canonicalProtocol,
        String namePrefix
) {
    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    public FrontendDescriptor {
        if (id == null || !VALID_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("id must match " + VALID_ID.pattern());
        }
        if (canonicalProtocol == null) {
            throw new IllegalArgumentException("canonicalProtocol cannot be null");
        }
        namePrefix = namePrefix == null ? "" : namePrefix;
        if (namePrefix.length() > 16 || namePrefix.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("namePrefix must be at most 16 characters without control characters");
        }
    }
}
