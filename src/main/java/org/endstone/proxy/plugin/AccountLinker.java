package org.endstone.proxy.plugin;

import java.util.Optional;

@FunctionalInterface
public interface AccountLinker {
    Optional<LinkedAccount> linkedTo(AccountLogin login) throws Exception;
}
