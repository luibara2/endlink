package org.endstone.proxy.frontend;

/** The fail-closed result of trying to admit a direct frontend connection. */
public sealed interface FrontendOpenResult
        permits FrontendOpenResult.Accepted, FrontendOpenResult.Rejected {

    record Accepted(FrontendConnection connection) implements FrontendOpenResult {
        public Accepted {
            if (connection == null) {
                throw new IllegalArgumentException("connection cannot be null");
            }
        }
    }

    record Rejected(RejectionCode code, String message) implements FrontendOpenResult {
        public Rejected {
            if (code == null) {
                throw new IllegalArgumentException("code cannot be null");
            }
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("message cannot be blank");
            }
        }
    }

    enum RejectionCode {
        FRONTEND_CLOSED,
        DUPLICATE_IDENTITY,
        INVALID_IDENTITY,
        PROXY_FULL,
        PROXY_SHUTTING_DOWN,
        INTERNAL_ERROR,
        LOGIN_REFUSED
    }
}
