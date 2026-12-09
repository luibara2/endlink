package org.endstone.proxy.protocol;

import org.cloudburstmc.protocol.bedrock.data.InputMode;
import org.cloudburstmc.protocol.bedrock.data.PlayerActionType;
import org.cloudburstmc.protocol.bedrock.data.SoundEvent;
import org.cloudburstmc.protocol.bedrock.packet.LevelSoundEventPacket;
import org.cloudburstmc.protocol.bedrock.packet.ServerboundDataStorePacket;
import org.cloudburstmc.protocol.bedrock.data.PlayerAuthInputData;
import org.cloudburstmc.protocol.bedrock.packet.AvailableCommandsPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.ClientboundDataStorePacket;
import org.cloudburstmc.protocol.bedrock.packet.CommandRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayerActionPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayerAuthInputPacket;
import org.endstone.proxy.protocol.block.BlockStateTranslation;
import org.endstone.proxy.protocol.block.BlockStateUpgrade;

public final class ModernClientTo2225Translator implements PacketTranslator {
    public static final ModernClientTo2225Translator INSTANCE = new ModernClientTo2225Translator();

    private static final BlockStateTranslation BLOCKS =
            new BlockStateTranslation(BlockStateUpgrade.load("/blockstate/2225-to-2259.json"));

    private ModernClientTo2225Translator() {
    }

    public static BlockStateTranslation blocks() {
        return BLOCKS;
    }

    @Override
    public BedrockPacket translateServerbound(BedrockPacket packet, TranslationContext context) {
        if (packet instanceof PlayerAuthInputPacket input) {
            input.getInputData().remove(PlayerAuthInputData.SWAP_OFFHAND);
            if (input.getInputMode() == InputMode.GAME_PAD_AND_MOUSE) {
                input.setInputMode(InputMode.GAMEPAD);
            }
        }
        if (packet instanceof ServerboundDataStorePacket) {
            return null;
        }
        if (packet instanceof PlayerActionPacket action && action.getAction() == PlayerActionType.SWAP_OFFHAND) {
            return null;
        }
        if (packet instanceof CommandRequestPacket command) {
            command.setCommandVersion("latest");
        }
        return BLOCKS.rewriteServerbound(packet, BLOCKS.toOlder());
    }

    @Override
    public BedrockPacket translateClientbound(BedrockPacket packet, TranslationContext context) {
        EntityHeartbeatSound.remap(packet, 615, 620);
        if (packet instanceof ClientboundDataStorePacket) {
            return null;
        }
        if (packet instanceof LevelSoundEventPacket sound && sound.getSound() == SoundEvent.ICE_BALL_BREAK) {
            return null;
        }
        String name = packet.getClass().getSimpleName();
        if (name.equals("AddVolumeEntityPacket") || name.equals("RemoveVolumeEntityPacket")) {
            return null;
        }
        return BLOCKS.rewriteClientbound(packet, BLOCKS.toNewer());
    }

    @Override
    public AvailableCommandsPacket translateCommandTree(AvailableCommandsPacket packet, TranslationContext context) {
        return packet;
    }
}
