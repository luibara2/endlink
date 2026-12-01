package org.cloudburstmc.protocol.bedrock.codec.v2225.serializer;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225;
import org.cloudburstmc.protocol.bedrock.data.inventory.HandSlot;
import org.cloudburstmc.protocol.bedrock.packet.AnimatePacket;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 1.26.60 clients send swing source names this build's enum does not list. The lookup returned null
 * and re-encoding threw, so every arm swing was dropped and logged with a full stack trace, several
 * times a second per player, filling the proxy log by gigabytes a day.
 */
final class AnimateSerializerV2225Test {
    @Test
    void relaysAnUnknownSwingSourceUnchanged() {
        ByteBuf original = Unpooled.buffer();
        AnimatePacket packet = new AnimatePacket();
        packet.setAction(AnimatePacket.Action.SWING_ARM);
        packet.setRuntimeEntityId(66);
        packet.setUnknownSwingSource("somethingnew");
        packet.setHand(HandSlot.MAINHAND);
        AnimateSerializer_v2225.INSTANCE.serialize(original, helper(), packet);
        byte[] originalBytes = bytes(original.duplicate());

        AnimatePacket decoded = new AnimatePacket();
        AnimateSerializer_v2225.INSTANCE.deserialize(original, helper(), decoded);
        assertEquals(AnimatePacket.SwingSource.NONE, decoded.getSwingSource());
        assertEquals("somethingnew", decoded.getUnknownSwingSource());

        ByteBuf reencoded = Unpooled.buffer();
        AnimateSerializer_v2225.INSTANCE.serialize(reencoded, helper(), decoded);
        assertArrayEquals(originalBytes, bytes(reencoded));
    }

    @Test
    void aMissingSwingSourceEncodesAsNone() {
        AnimatePacket packet = new AnimatePacket();
        packet.setAction(AnimatePacket.Action.SWING_ARM);
        packet.setRuntimeEntityId(66);
        packet.setSwingSource(null);

        ByteBuf buffer = Unpooled.buffer();
        AnimateSerializer_v2225.INSTANCE.serialize(buffer, helper(), packet);

        AnimatePacket decoded = new AnimatePacket();
        AnimateSerializer_v2225.INSTANCE.deserialize(buffer, helper(), decoded);
        assertEquals(AnimatePacket.SwingSource.NONE, decoded.getSwingSource());
        assertNull(decoded.getUnknownSwingSource());
    }

    @Test
    void knownSwingSourcesStillRoundTrip() {
        AnimatePacket packet = new AnimatePacket();
        packet.setAction(AnimatePacket.Action.SWING_ARM);
        packet.setRuntimeEntityId(5);
        packet.setSwingSource(AnimatePacket.SwingSource.ATTACK);
        packet.setHand(HandSlot.OFFHAND);

        ByteBuf buffer = Unpooled.buffer();
        AnimateSerializer_v2225.INSTANCE.serialize(buffer, helper(), packet);
        AnimatePacket decoded = new AnimatePacket();
        AnimateSerializer_v2225.INSTANCE.deserialize(buffer, helper(), decoded);

        assertEquals(AnimatePacket.SwingSource.ATTACK, decoded.getSwingSource());
        assertEquals(HandSlot.OFFHAND, decoded.getHand());
        assertNull(decoded.getUnknownSwingSource());
    }

    private static BedrockCodecHelper helper() {
        return Bedrock_v2225.CODEC.createHelper();
    }

    private static byte[] bytes(ByteBuf buffer) {
        byte[] copy = new byte[buffer.readableBytes()];
        buffer.getBytes(buffer.readerIndex(), copy);
        return copy;
    }
}
