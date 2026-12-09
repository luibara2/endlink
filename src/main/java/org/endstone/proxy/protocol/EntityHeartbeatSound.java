package org.endstone.proxy.protocol;

import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataMap;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataTypes;
import org.cloudburstmc.protocol.bedrock.packet.AddEntityPacket;
import org.cloudburstmc.protocol.bedrock.packet.AddItemEntityPacket;
import org.cloudburstmc.protocol.bedrock.packet.AddPlayerPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.SetEntityDataPacket;

final class EntityHeartbeatSound {
    private EntityHeartbeatSound() {
    }

    static void remap(BedrockPacket packet, int from, int to) {
        EntityDataMap metadata = null;
        if (packet instanceof SetEntityDataPacket entityData) {
            metadata = entityData.getMetadata();
        } else if (packet instanceof AddEntityPacket addEntity) {
            metadata = addEntity.getMetadata();
        } else if (packet instanceof AddPlayerPacket addPlayer) {
            metadata = addPlayer.getMetadata();
        } else if (packet instanceof AddItemEntityPacket addItem) {
            metadata = addItem.getMetadata();
        }
        if (metadata == null || metadata.isEmpty()) {
            return;
        }
        Integer value = metadata.get(EntityDataTypes.HEARTBEAT_SOUND_EVENT);
        if (value != null && value == from) {
            metadata.putType(EntityDataTypes.HEARTBEAT_SOUND_EVENT, to);
        }
    }
}
