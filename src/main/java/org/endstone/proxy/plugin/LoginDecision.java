package org.endstone.proxy.plugin;

public final class LoginDecision {
    private static final LoginDecision ALLOW = new LoginDecision(true, "");

    private final boolean allowed;
    private final String message;

    private LoginDecision(boolean allowed, String message) {
        this.allowed = allowed;
        this.message = message;
    }

    public static LoginDecision allow() {
        return ALLOW;
    }

    public static LoginDecision deny(String message) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("a refused login needs a message the player can read");
        }
        return new LoginDecision(false, message);
    }

    public boolean allowed() {
        return allowed;
    }

    public String message() {
        return message;
    }
}
