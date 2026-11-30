package org.endstone.proxy.plugin;

@FunctionalInterface
public interface LoginCheck {
    LoginDecision check(LoginAttempt attempt) throws Exception;
}
