package org.endstone.proxy.backend;

import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.protocol.bedrock.data.BlockChangeEntry;
import org.cloudburstmc.protocol.bedrock.packet.AddEntityPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateBlockPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateSubChunkBlocksPacket;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeferredSwitchWorldStateTest {
    private final ProxyConnection connection = new ProxyConnection(null, null, null, null, null, null);

    @Test
    void blocksThatKeepChangingDoNotPushOutTheRestOfTheWorld() {
        BedrockPacket last = null;
        for (int i = 0; i < 3 * ProxyConnection.MAX_DEFERRED_SWITCH_WORLD_STATE; i++) {
            last = i % 2 == 0 ? block(i % 10, 0) : section(i % 10, BlockChangeEntry.MessageType.NONE);
            assertTrue(connection.addDeferredSwitchWorldState(last));
        }
        AddEntityPacket entity = new AddEntityPacket();
        assertTrue(connection.addDeferredSwitchWorldState(entity));

        List<BedrockPacket> kept = connection.drainDeferredSwitchWorldState();
        assertSame(entity, kept.get(kept.size() - 1));
        assertSame(last, kept.get(kept.size() - 2));
        assertTrue(kept.size() <= ProxyConnection.MAX_DEFERRED_SWITCH_WORLD_STATE);
    }

    @Test
    void onlyTheNewestChangeOfABlockIsKeptAndOrderStays() {
        UpdateBlockPacket old = block(1, 0);
        AddEntityPacket entity = new AddEntityPacket();
        UpdateBlockPacket otherLayer = block(1, 1);
        UpdateBlockPacket newest = block(1, 0);
        List<BedrockPacket> packets = new java.util.ArrayList<>(List.of(old, entity, otherLayer, newest));

        assertEquals(1, SupersededBlockUpdates.removeFrom(packets));

        assertSame(entity, packets.get(0));
        assertSame(otherLayer, packets.get(1));
        assertSame(newest, packets.get(2));
    }

    @Test
    void aSectionUpdateStaysWhileOneOfItsBlocksIsStillTheNewest() {
        UpdateSubChunkBlocksPacket both = section(1, BlockChangeEntry.MessageType.NONE);
        both.getStandardBlocks().addAll(section(2, BlockChangeEntry.MessageType.NONE).getStandardBlocks());
        UpdateSubChunkBlocksPacket falling = section(1, BlockChangeEntry.MessageType.CREATE);
        UpdateSubChunkBlocksPacket newest = section(1, BlockChangeEntry.MessageType.NONE);
        List<BedrockPacket> packets = new java.util.ArrayList<>(List.of(both, falling, newest));

        assertEquals(0, SupersededBlockUpdates.removeFrom(packets));
    }

    @Test
    void aBufferFullOfDifferentBlocksStillHasALimit() {
        for (int i = 0; i < ProxyConnection.MAX_DEFERRED_SWITCH_WORLD_STATE; i++) {
            assertTrue(connection.addDeferredSwitchWorldState(block(i, 0)));
        }
        assertFalse(connection.addDeferredSwitchWorldState(block(-1, 0)));
        assertEquals(ProxyConnection.MAX_DEFERRED_SWITCH_WORLD_STATE, connection.drainDeferredSwitchWorldState().size());
        assertTrue(connection.addDeferredSwitchWorldState(block(-1, 0)));
    }

    private static UpdateBlockPacket block(int x, int layer) {
        UpdateBlockPacket packet = new UpdateBlockPacket();
        packet.setBlockPosition(Vector3i.from(x, 0, 0));
        packet.setDataLayer(layer);
        return packet;
    }

    private static UpdateSubChunkBlocksPacket section(int x, BlockChangeEntry.MessageType type) {
        UpdateSubChunkBlocksPacket packet = new UpdateSubChunkBlocksPacket();
        packet.setPosition(Vector3i.ZERO);
        packet.getStandardBlocks().add(new BlockChangeEntry(Vector3i.from(x, 0, 0), null, 3, 0, type));
        return packet;
    }
}
