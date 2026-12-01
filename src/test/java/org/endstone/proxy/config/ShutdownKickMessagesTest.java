package org.endstone.proxy.config;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PowerNukkitX says "Server closed" when it stops, so under auto its players were dropped on every
 * restart instead of being moved to the hub. A shutdown notice decides nothing about the player.
 */
class ShutdownKickMessagesTest {

    @Test
    void theDefaultsRecogniseCommonShutdownNotices() {
        ShutdownKickMessages messages = ShutdownKickMessages.defaults();

        assertTrue(messages.matches("Server closed"));
        assertTrue(messages.matches("§cServer closed."));
        assertTrue(messages.matches("  server RESTARTING!  "));
        assertTrue(messages.matches("Server is shutting down..."));
        assertTrue(messages.matches("disconnectionScreen.serverShutdown"));
    }

    @Test
    void aBanThatMentionsARestartStillStands() {
        ShutdownKickMessages messages = ShutdownKickMessages.defaults();

        assertFalse(messages.matches("You have been banned until the server restart"));
        assertFalse(messages.matches("Kicked by staff: server closed for you"));
        assertFalse(messages.matches(""));
        assertFalse(messages.matches(null));
    }

    @Test
    void absentMeansDefaultsAndBlankMeansNone() {
        assertTrue(ProxyConfig.from(new Properties()).failover().shutdownKickMessages().matches("Server closed"));

        Properties none = new Properties();
        none.setProperty("failover.shutdownKickMessages", "");
        assertFalse(ProxyConfig.from(none).failover().shutdownKickMessages().matches("Server closed"));
    }

    @Test
    void customPhrasesReplaceTheDefaults() {
        Properties properties = new Properties();
        properties.setProperty("failover.shutdownKickMessages", "Back in a minute!, Daily restart  # ours");

        ShutdownKickMessages messages = ProxyConfig.from(properties).failover().shutdownKickMessages();

        assertTrue(messages.matches("back in a minute"));
        assertTrue(messages.matches("§eDaily restart."));
        assertFalse(messages.matches("Server closed"));
    }
}
