package org.endstone.proxy.backend;

import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.protocol.bedrock.data.BlockChangeEntry;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateBlockPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateSubChunkBlocksPacket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class SupersededBlockUpdates {
    private SupersededBlockUpdates() {
    }

    static int removeFrom(List<BedrockPacket> packets) {
        Set<Object> changedLater = new HashSet<>();
        List<BedrockPacket> kept = new ArrayList<>(packets.size());
        for (int i = packets.size() - 1; i >= 0; i--) {
            BedrockPacket packet = packets.get(i);
            if (!isSuperseded(packet, changedLater)) {
                kept.add(packet);
            }
        }
        int removed = packets.size() - kept.size();
        if (removed > 0) {
            Collections.reverse(kept);
            packets.clear();
            packets.addAll(kept);
        }
        return removed;
    }

    private static boolean isSuperseded(BedrockPacket packet, Set<Object> changedLater) {
        if (packet instanceof UpdateBlockPacket update) {
            return !changedLater.add(new SingleBlock(update.getBlockPosition(), update.getDataLayer()));
        }
        if (packet instanceof UpdateSubChunkBlocksPacket update) {
            boolean standard = addAll(update, update.getStandardBlocks(), 0, changedLater);
            boolean extra = addAll(update, update.getExtraBlocks(), 1, changedLater);
            return !standard && !extra;
        }
        return false;
    }

    private static boolean addAll(
            UpdateSubChunkBlocksPacket update, List<BlockChangeEntry> blocks, int layer, Set<Object> changedLater) {
        boolean needed = false;
        for (BlockChangeEntry block : blocks) {
            needed |= changedLater.add(new SectionBlock(update.getPosition(), block.getPosition(), layer));
            needed |= block.getMessageType() != null && block.getMessageType() != BlockChangeEntry.MessageType.NONE;
        }
        return needed;
    }

    private record SingleBlock(Vector3i position, int layer) {
    }

    private record SectionBlock(Vector3i section, Vector3i position, int layer) {
    }
}
