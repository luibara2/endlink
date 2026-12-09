package org.endstone.proxy.protocol;

import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataMap;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataTypes;
import org.cloudburstmc.protocol.bedrock.packet.SetEntityDataPacket;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EntityHeartbeatSoundTest {
    private static SetEntityDataPacket packetWith(int heartbeat) {
        SetEntityDataPacket packet = new SetEntityDataPacket();
        EntityDataMap metadata = new EntityDataMap();
        metadata.putType(EntityDataTypes.HEARTBEAT_SOUND_EVENT, heartbeat);
        packet.setMetadata(metadata);
        return packet;
    }

    @Test
    void oldNoneValueBecomesNewNoneValueAcrossTheSteps() {
        SetEntityDataPacket packet = packetWith(614);
        TranslationContext context = null;

        ModernClientTo2193Translator.INSTANCE.translateClientbound(packet, context);
        assertEquals(615, packet.getMetadata().get(EntityDataTypes.HEARTBEAT_SOUND_EVENT));

        ModernClientTo2225Translator.INSTANCE.translateClientbound(packet, context);
        assertEquals(620, packet.getMetadata().get(EntityDataTypes.HEARTBEAT_SOUND_EVENT));
    }

    @Test
    void otherValuesAreLeftAlone() {
        SetEntityDataPacket packet = packetWith(376);
        EntityHeartbeatSound.remap(packet, 614, 615);
        EntityHeartbeatSound.remap(packet, 615, 620);
        assertEquals(376, packet.getMetadata().get(EntityDataTypes.HEARTBEAT_SOUND_EVENT));
    }
}
