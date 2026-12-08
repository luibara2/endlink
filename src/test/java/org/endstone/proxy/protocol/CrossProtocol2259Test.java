package org.endstone.proxy.protocol;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225;
import org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259;
import org.cloudburstmc.protocol.bedrock.data.PacketRecipient;
import org.cloudburstmc.protocol.bedrock.data.PlayerActionType;
import org.cloudburstmc.protocol.bedrock.packet.PlayerActionPacket;
import org.cloudburstmc.protocol.bedrock.packet.InventoryContentPacket;
import org.cloudburstmc.protocol.bedrock.data.inventory.ContainerId;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemData;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.ClientboundDataStorePacket;
import org.cloudburstmc.protocol.bedrock.packet.PlaySoundPacket;
import org.cloudburstmc.protocol.bedrock.packet.TextPacket;
import org.cloudburstmc.math.vector.Vector3f;
import org.endstone.proxy.protocol.block.BedrockBlockStateHash;
import org.endstone.proxy.protocol.block.BlockStateValue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CrossProtocol2259Test {

    private static final BedrockCodec OLD = Bedrock_v2225.CODEC;
    private static final BedrockCodec NEW = Bedrock_v2259.CODEC;

    @Test
    void newClientsReachEveryOlderBackend() {
        ProtocolRegistry registry = ProtocolRegistry.createDefault();
        for (int backend : new int[]{2225, 2193, 2169, 2168, 1001}) {
            assertEquals(true, registry.findBinding(2259, backend).isPresent(), "2259 -> " + backend);
        }
    }

    @Test
    void aSoundFromAnOlderBackendReencodes() {
        PlaySoundPacket packet = new PlaySoundPacket();
        packet.setSound("random.orb");
        packet.setPosition(Vector3f.from(1, 2, 3));
        packet.setVolume(1);
        packet.setPitch(1);

        PlaySoundPacket received = (PlaySoundPacket) roundTrip(NEW, translate(roundTrip(OLD, packet)));
        assertEquals("random.orb", received.getSound());
        assertNull(received.getStartDelaySeconds());
    }

    @Test
    void aTranslatedMessageFromAnOlderBackendReencodes() {
        TextPacket packet = new TextPacket();
        packet.setType(TextPacket.Type.TRANSLATION);
        packet.setNeedsTranslation(true);
        packet.setMessage("%multiplayer.player.joined");
        packet.setParameters(new ArrayList<>(List.of("Steve")));
        packet.setXuid("");

        TextPacket received = (TextPacket) roundTrip(NEW, translate(roundTrip(OLD, packet)));
        assertEquals(List.of("Steve"), received.getParameters());
    }

    @Test
    void dataStoreUpdatesAreNotRelayedAcrossTheStep() {
        assertNull(translate(new ClientboundDataStorePacket()));
    }

    @Test
    void offhandSwapActionsAreDroppedAllTheWayDownTheChain() {
        PlayerActionPacket packet = new PlayerActionPacket();
        packet.setAction(PlayerActionType.SWAP_OFFHAND);
        assertNull(ProtocolRegistry.createDefault().findBinding(2259, 2168).orElseThrow()
                .translator().translateServerbound(packet, null));
    }

    @Test
    void thePlayerUiGrowsToTheSizeNewClientsExpect() {
        InventoryContentPacket packet = new InventoryContentPacket();
        packet.setContainerId(ContainerId.UI);
        packet.setContents(new ArrayList<>(Collections.nCopies(54, ItemData.AIR)));
        InventoryContentPacket translated = (InventoryContentPacket) ProtocolRegistry.createDefault()
                .findBinding(2259, 2168).orElseThrow().translator().translateClientbound(packet, null);
        assertEquals(57, translated.getContents().size());
    }

    @Test
    void repeatersAndScaffoldingAreRenumbered() {
        for (String name : new String[]{"minecraft:unpowered_repeater", "minecraft:powered_repeater"}) {
            int old = BedrockBlockStateHash.of(name, List.of(
                    BlockStateValue.of("minecraft:cardinal_direction", BlockStateValue.Type.fromMetadata("string"), "north"),
                    BlockStateValue.of("repeater_delay", BlockStateValue.Type.fromMetadata("int"), 0)));
            int newer = ModernClientTo2225Translator.blocks().upgrade().toNewer(old);
            assertNotEquals(old, newer, name);
            assertEquals(old, ModernClientTo2225Translator.blocks().upgrade().toOlder(newer), name);
            assertEquals(old, ModernClientTo2193Translator.blocks().upgrade().toNewer(old), name);
        }
        assertEquals(16, ModernClientTo2225Translator.blocks().upgrade().upgradeCount() - 32);
    }

    private static BedrockPacket translate(BedrockPacket packet) {
        return ModernClientTo2225Translator.INSTANCE.translateClientbound(packet, null);
    }

    private static BedrockPacket roundTrip(BedrockCodec codec, BedrockPacket packet) {
        BedrockCodecHelper helper = codec.createHelper();
        ByteBuf buffer = Unpooled.buffer();
        try {
            codec.tryEncode(helper, buffer, packet);
            int id = codec.getPacketDefinition(packet.getClass()).getId();
            return codec.tryDecode(helper, buffer, id, PacketRecipient.CLIENT);
        } finally {
            buffer.release();
        }
    }
}
