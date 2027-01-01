package org.endstone.proxy.palette;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.protocol.bedrock.data.biome.BiomeDefinitionData;
import org.cloudburstmc.protocol.bedrock.data.biome.BiomeDefinitions;
import org.cloudburstmc.protocol.bedrock.packet.BiomeDefinitionListPacket;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class ClientBiomeIdsTest {
    private final ClientBiomeIds ids = new ClientBiomeIds();

    @Test
    void oneBackendKeepsItsIds() {
        assertEquals(Map.of(), ids.apply("hub", list("a:one", 30000, "a:two", 30001)));
    }

    @Test
    void comingBackToABackendGivesTheSameIdsAgain() {
        ids.apply("hub", list("a:one", 30000));
        Map<Integer, Integer> first = ids.apply("survival", list("b:one", 30000, "b:two", 30001));
        assertEquals(Map.of(), ids.apply("hub", list("a:one", 30000)));

        assertEquals(Map.of(30000, 30002), first);
        assertEquals(first, ids.apply("survival", list("b:one", 30000, "b:two", 30001)));
    }

    @Test
    void theSameBiomeUnderAnotherIdIsSentWithTheIdTheClientKnows() {
        ids.apply("hub", list("a:one", 30000, "a:two", 30001));
        BiomeDefinitionListPacket swapped = list("a:two", 30000, "a:one", 30001);

        assertEquals(Map.of(30000, 30001, 30001, 30000), ids.apply("survival", swapped));
        assertEquals(30001, swapped.getBiomes().getDefinitions().get("a:two").getId());
        assertEquals(30000, swapped.getBiomes().getDefinitions().get("a:one").getId());
    }

    @Test
    void vanillaBiomesAreNeverMoved() {
        ids.apply("hub", list("plains", 1, "ocean", null));

        assertEquals(Map.of(), ids.apply("survival", list("minecraft:plains", 1, "minecraft:ocean", null)));
    }

    @Test
    void aWholeChunkKeepsEverythingButTheMovedBiome() {
        ByteBuf rewritten = ChunkBiomeRewriter.rewrite(wholeChunk(30000), 2, Map.of(30000, 30005));

        assertEquals(wholeChunk(30005), rewritten);
    }

    @Test
    void aChunkWithoutAMovedBiomeOrWithAnUnknownShapeIsLeftAlone() {
        assertNull(ChunkBiomeRewriter.rewrite(wholeChunk(1), 2, Map.of(30000, 30005)));
        assertNull(ChunkBiomeRewriter.rewrite(wholeChunk(30000), 3, Map.of(30000, 30005)));
        assertNull(ChunkBiomeRewriter.rewrite(wholeChunk(30000).writerIndex(40), 2, Map.of(30000, 30005)));
    }

    private static ByteBuf wholeChunk(int biome) {
        ByteBuf data = Unpooled.buffer();
        data.writeBytes(new byte[]{9, 1, 0, 1});
        VarInts.writeInt(data, 1);
        VarInts.writeInt(data, 30000);
        data.writeBytes(new byte[]{9, 1, 1, 3});
        data.writeZero(512);
        VarInts.writeInt(data, 2);
        VarInts.writeInt(data, 30000);
        VarInts.writeInt(data, 7);
        data.writeByte(3);
        data.writeZero(512);
        VarInts.writeInt(data, 2);
        VarInts.writeInt(data, 4);
        VarInts.writeInt(data, biome);
        data.writeByte(255);
        data.writeByte(1);
        VarInts.writeInt(data, biome);
        data.writeByte(0);
        data.writeBytes(new byte[]{10, 0, 0});
        return data;
    }

    private static BiomeDefinitionListPacket list(Object... namesAndIds) {
        Map<String, BiomeDefinitionData> definitions = new LinkedHashMap<>();
        for (int i = 0; i < namesAndIds.length; i += 2) {
            definitions.put((String) namesAndIds[i], new BiomeDefinitionData((Integer) namesAndIds[i + 1],
                    0.5f, 0.5f, 0, 0, 0, Color.BLUE, true, List.of("plains"), null));
        }
        BiomeDefinitionListPacket packet = new BiomeDefinitionListPacket();
        packet.setBiomes(new BiomeDefinitions(definitions));
        return packet;
    }
}
