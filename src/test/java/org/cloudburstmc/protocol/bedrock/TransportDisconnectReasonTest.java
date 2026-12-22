package org.cloudburstmc.protocol.bedrock;

import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.netty.channel.TransportDisconnectReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class TransportDisconnectReasonTest {
    @Test
    void aNetherNetPlayersRealLeaveReasonIsKept() {
        assertEquals("disconnect.closed", reasonAfter(TransportDisconnectReason.CLOSED_BY_REMOTE_PEER));
        assertEquals("disconnect.closed", reasonAfter(TransportDisconnectReason.ABORTED_BY_REMOTE_PEER));
        assertEquals("disconnect.timeout", reasonAfter(TransportDisconnectReason.TIMED_OUT));
        assertEquals("disconnect.lost", reasonAfter(TransportDisconnectReason.CONNECTION_LOST));
        assertEquals("QUEUE_TOO_LONG", reasonAfter(TransportDisconnectReason.QUEUE_TOO_LONG));
    }

    @Test
    void theFirstReasonStaysWhenTheConnectionThenCloses() {
        assertEquals("QUEUE_TOO_LONG", reasonAfter(
                TransportDisconnectReason.QUEUE_TOO_LONG, TransportDisconnectReason.CLOSED_BY_REMOTE_PEER));
    }

    private static String reasonAfter(TransportDisconnectReason... reasons) {
        EmbeddedChannel channel = new EmbeddedChannel();
        BedrockPeer peer = new BedrockPeer(channel, BedrockServerSession::new);
        BedrockSession session = new BedrockServerSession(peer, 0);
        peer.sessions.put(0, session);
        channel.pipeline().addLast(peer);
        for (TransportDisconnectReason reason : reasons) {
            channel.pipeline().fireUserEventTriggered(reason);
        }
        String seen = session.getDisconnectReason().toString();
        channel.finishAndReleaseAll();
        return seen;
    }
}
