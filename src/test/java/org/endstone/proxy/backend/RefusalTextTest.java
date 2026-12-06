package org.endstone.proxy.backend;

import org.cloudburstmc.protocol.bedrock.packet.DisconnectPacket;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefusalTextTest {
    @Test
    void aBackendsOwnBanTextIsRelayedUnchanged() {
        DisconnectPacket packet = new DisconnectPacket();
        packet.setKickMessage("You are banned. Time remaining: 5h");

        assertEquals("You are banned. Time remaining: 5h", RefusalText.of(packet));
    }

    @Test
    void clientTranslationKeysBecomeReadableText() {
        DisconnectPacket packet = new DisconnectPacket();
        packet.setKickMessage("disconnectionScreen.invalidSkin");

        assertTrue(RefusalText.of(packet).contains("skin"), RefusalText.of(packet));
    }

    @Test
    void aKickWithoutTextStillSaysSomething() {
        DisconnectPacket packet = new DisconnectPacket();
        packet.setKickMessage("");

        assertTrue(RefusalText.of(packet).startsWith("The server closed the connection"));
    }

    @Test
    void aShutdownNoticeIsRetryableButABanIsNot() {
        DisconnectPacket restart = new DisconnectPacket();
        restart.setKickMessage("Server closed");
        DisconnectPacket ban = new DisconnectPacket();
        ban.setKickMessage("You are banned. Time remaining: 5h");

        assertTrue(RefusalText.isShutdown(restart));
        org.junit.jupiter.api.Assertions.assertFalse(RefusalText.isShutdown(ban));
    }
}
