package org.endstone.proxy.backend;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackendProtocolDetectorTest {
    private static final byte[] BDS_1_26_60_EMPTY_PONG = HexFormat.of().parseHex(
            "1c0000000000000000bdbc6bbc40ccf1a900ffff00fefefefefdfdfdfd12345678");
    private static final byte[] MAGIC = HexFormat.of().parseHex("00ffff00fefefefefdfdfdfd12345678");

    private DatagramSocket server;
    private Thread responder;

    @AfterEach
    void tearDown() throws Exception {
        if (server != null) {
            server.close();
        }
        if (responder != null) {
            responder.join(2_000);
        }
    }

    @Test
    void aPongWithoutServerInfoStillCountsAsRakNet() throws Exception {
        InetSocketAddress backend = answerWith(BDS_1_26_60_EMPTY_PONG);
        BackendProtocolDetector detector = new BackendProtocolDetector(500, 1);

        assertTrue(detector.answers(backend));
        assertThrows(IOException.class, () -> detector.detect(backend));
    }

    @Test
    void aFullPongIsReadForItsVersion() throws Exception {
        InetSocketAddress backend = answerWith(fullPong("MCPE;Test;2225;1.26.60;0;10;1;World;Survival;1;19132;19133;"));
        BackendProtocolDetector detector = new BackendProtocolDetector(500, 1);

        assertTrue(detector.answers(backend));
        assertEquals(2225, detector.detect(backend).protocolVersion());
        assertEquals("1.26.60", detector.detect(backend).version());
    }

    @Test
    void silenceIsNotRakNet() throws Exception {
        server = new DatagramSocket(0, InetAddress.getLoopbackAddress());
        InetSocketAddress backend = new InetSocketAddress(InetAddress.getLoopbackAddress(), server.getLocalPort());

        assertFalse(new BackendProtocolDetector(200, 1).answers(backend));
    }

    @Test
    void somethingOtherThanAPongIsNotRakNet() {
        byte[] wrongMagic = BDS_1_26_60_EMPTY_PONG.clone();
        wrongMagic[21] = 0;
        byte[] wrongId = BDS_1_26_60_EMPTY_PONG.clone();
        wrongId[0] = 0x1d;

        assertTrue(BackendProtocolDetector.isPong(BDS_1_26_60_EMPTY_PONG, BDS_1_26_60_EMPTY_PONG.length));
        assertFalse(BackendProtocolDetector.isPong(wrongMagic, wrongMagic.length));
        assertFalse(BackendProtocolDetector.isPong(wrongId, wrongId.length));
        assertFalse(BackendProtocolDetector.isPong(BDS_1_26_60_EMPTY_PONG, 20));
    }

    private InetSocketAddress answerWith(byte[] reply) throws Exception {
        server = new DatagramSocket(0, InetAddress.getLoopbackAddress());
        DatagramSocket socket = server;
        responder = new Thread(() -> {
            byte[] buffer = new byte[2048];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket request = new DatagramPacket(buffer, buffer.length);
                    socket.receive(request);
                    socket.send(new DatagramPacket(reply, reply.length, request.getSocketAddress()));
                } catch (IOException closed) {
                    return;
                }
            }
        });
        responder.start();
        return new InetSocketAddress(InetAddress.getLoopbackAddress(), server.getLocalPort());
    }

    private static byte[] fullPong(String info) {
        byte[] text = info.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(1 + 8 + 8 + MAGIC.length + 2 + text.length)
                .put((byte) 0x1c)
                .putLong(0)
                .putLong(42)
                .put(MAGIC)
                .putShort((short) text.length)
                .put(text)
                .array();
    }
}
