package org.endstone.proxy.codec;

import org.cloudburstmc.protocol.bedrock.BedrockSession;
import org.cloudburstmc.protocol.bedrock.data.camera.CameraPreset;
import org.cloudburstmc.protocol.bedrock.data.definitions.BlockDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.packet.CameraPresetsPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemComponentPacket;
import org.cloudburstmc.protocol.bedrock.packet.StartGamePacket;
import org.cloudburstmc.protocol.common.DefinitionRegistry;
import org.cloudburstmc.protocol.common.NamedDefinition;
import org.cloudburstmc.protocol.common.SimpleDefinitionRegistry;
import org.endstone.proxy.listener.ListenerSession;
import org.endstone.proxy.palette.ItemPaletteMapping;
import org.endstone.proxy.session.ProxyClientSession;

public final class CodecDefinitionState {
    private static final DefinitionRegistry<BlockDefinition> UNKNOWN_BLOCKS = new UnknownBlockDefinitionRegistry();
    private static final DefinitionRegistry<ItemDefinition> UNKNOWN_ITEMS = new UnknownItemDefinitionRegistry();

    private CodecDefinitionState() {
    }

    public static void installFallbacks(BedrockSession session) {
        session.getPeer().getCodecHelper().setBlockDefinitions(UNKNOWN_BLOCKS);
        session.getPeer().getCodecHelper().setItemDefinitions(UNKNOWN_ITEMS);
    }

    public static void syncFromStartGame(
            BedrockSession backend,
            ProxyClientSession client,
            StartGamePacket packet
    ) {
        if (!packet.getItemDefinitions().isEmpty()) {
            syncItemDefinitions(backend, client, packet.getItemDefinitions());
        }
    }

    /** Binary-compatibility overload for addons compiled before transport-neutral client sessions. */
    public static void syncFromStartGame(
            BedrockSession backend,
            BedrockSession client,
            StartGamePacket packet
    ) {
        if (!packet.getItemDefinitions().isEmpty()) {
            syncItemDefinitions(backend, client, packet.getItemDefinitions());
        }
    }

    /** Resolves source calls where a legacy listener implements both supported session types. */
    public static void syncFromStartGame(
            BedrockSession backend,
            ListenerSession client,
            StartGamePacket packet
    ) {
        syncFromStartGame(backend, (ProxyClientSession) client, packet);
    }

    public static void syncFromItemComponents(
            BedrockSession backend,
            ProxyClientSession client,
            ItemComponentPacket packet
    ) {
        syncItemDefinitions(backend, client, packet.getItems());
    }

    /** Binary-compatibility overload for addons compiled before transport-neutral client sessions. */
    public static void syncFromItemComponents(
            BedrockSession backend,
            BedrockSession client,
            ItemComponentPacket packet
    ) {
        syncItemDefinitions(backend, client, packet.getItems());
    }

    /** Resolves source calls where a legacy listener implements both supported session types. */
    public static void syncFromItemComponents(
            BedrockSession backend,
            ListenerSession client,
            ItemComponentPacket packet
    ) {
        syncFromItemComponents(backend, (ProxyClientSession) client, packet);
    }

    /**
     * Installs a per-backend item id translation instead of one shared registry.
     *
     * <p>Each side gets the registry that makes its <em>decode</em> produce definitions numbered for
     * the other side, which is what renumbers every item on re-encode without touching a serializer.
     * See {@link ItemPaletteMapping}.</p>
     */
    public static void installItemMapping(
            BedrockSession backend,
            ProxyClientSession client,
            ItemPaletteMapping mapping
    ) {
        backend.getPeer().getCodecHelper().setItemDefinitions(mapping.backendSide());
        client.codecHelper().setItemDefinitions(mapping.clientSide());
    }

    /** Binary-compatibility overload for addons compiled before transport-neutral client sessions. */
    public static void installItemMapping(
            BedrockSession backend,
            BedrockSession client,
            ItemPaletteMapping mapping
    ) {
        backend.getPeer().getCodecHelper().setItemDefinitions(mapping.backendSide());
        client.getPeer().getCodecHelper().setItemDefinitions(mapping.clientSide());
    }

    /** Resolves source calls where a legacy listener implements both supported session types. */
    public static void installItemMapping(
            BedrockSession backend,
            ListenerSession client,
            ItemPaletteMapping mapping
    ) {
        installItemMapping(backend, (ProxyClientSession) client, mapping);
    }

    public static void syncFromCameraPresets(
            BedrockSession backend,
            ProxyClientSession client,
            CameraPresetsPacket packet
    ) {
        SimpleDefinitionRegistry.Builder<NamedDefinition> builder = SimpleDefinitionRegistry.builder();
        for (int i = 0; i < packet.getPresets().size(); i++) {
            builder.add(CameraPresetDefinition.from(packet.getPresets().get(i), i));
        }

        DefinitionRegistry<NamedDefinition> definitions = builder.build();
        backend.getPeer().getCodecHelper().setCameraPresetDefinitions(definitions);
        client.codecHelper().setCameraPresetDefinitions(definitions);
    }

    /** Binary-compatibility overload for addons compiled before transport-neutral client sessions. */
    public static void syncFromCameraPresets(
            BedrockSession backend,
            BedrockSession client,
            CameraPresetsPacket packet
    ) {
        SimpleDefinitionRegistry.Builder<NamedDefinition> builder = SimpleDefinitionRegistry.builder();
        for (int i = 0; i < packet.getPresets().size(); i++) {
            builder.add(CameraPresetDefinition.from(packet.getPresets().get(i), i));
        }

        DefinitionRegistry<NamedDefinition> definitions = builder.build();
        backend.getPeer().getCodecHelper().setCameraPresetDefinitions(definitions);
        client.getPeer().getCodecHelper().setCameraPresetDefinitions(definitions);
    }

    /** Resolves source calls where a legacy listener implements both supported session types. */
    public static void syncFromCameraPresets(
            BedrockSession backend,
            ListenerSession client,
            CameraPresetsPacket packet
    ) {
        syncFromCameraPresets(backend, (ProxyClientSession) client, packet);
    }

    private static void syncItemDefinitions(
            BedrockSession backend,
            ProxyClientSession client,
            Iterable<? extends ItemDefinition> itemDefinitions
    ) {
        SimpleDefinitionRegistry.Builder<ItemDefinition> builder = SimpleDefinitionRegistry.builder();
        builder.add(ItemDefinition.AIR);
        builder.add(new SimpleItemDefinition("minecraft:empty", 0, false));
        for (ItemDefinition definition : itemDefinitions) {
            builder.add(definition);
        }

        DefinitionRegistry<ItemDefinition> definitions = builder.build();
        backend.getPeer().getCodecHelper().setItemDefinitions(definitions);
        client.codecHelper().setItemDefinitions(definitions);
    }

    private static void syncItemDefinitions(
            BedrockSession backend,
            BedrockSession client,
            Iterable<? extends ItemDefinition> itemDefinitions
    ) {
        SimpleDefinitionRegistry.Builder<ItemDefinition> builder = SimpleDefinitionRegistry.builder();
        builder.add(ItemDefinition.AIR);
        builder.add(new SimpleItemDefinition("minecraft:empty", 0, false));
        for (ItemDefinition definition : itemDefinitions) {
            builder.add(definition);
        }

        DefinitionRegistry<ItemDefinition> definitions = builder.build();
        backend.getPeer().getCodecHelper().setItemDefinitions(definitions);
        client.getPeer().getCodecHelper().setItemDefinitions(definitions);
    }

    public static DefinitionRegistry<BlockDefinition> unknownBlockDefinitions() {
        return UNKNOWN_BLOCKS;
    }

    public static DefinitionRegistry<ItemDefinition> unknownItemDefinitions() {
        return UNKNOWN_ITEMS;
    }

    private record UnknownBlockDefinition(int runtimeId) implements BlockDefinition {
        @Override
        public int getRuntimeId() {
            return runtimeId;
        }
    }

    private static final class UnknownBlockDefinitionRegistry implements DefinitionRegistry<BlockDefinition> {
        @Override
        public BlockDefinition getDefinition(int runtimeId) {
            return new UnknownBlockDefinition(runtimeId);
        }

        @Override
        public boolean isRegistered(BlockDefinition definition) {
            return definition != null;
        }
    }

    private record UnknownItemDefinition(String identifier, int runtimeId) implements ItemDefinition {
        private static UnknownItemDefinition fromRuntimeId(int runtimeId) {
            return new UnknownItemDefinition("minecraft:unknown_" + runtimeId, runtimeId);
        }

        private static UnknownItemDefinition fromIdentifier(String identifier) {
            return new UnknownItemDefinition(identifier == null ? "" : identifier, 0);
        }

        @Override
        public String getIdentifier() {
            return identifier;
        }

        @Override
        public int getRuntimeId() {
            return runtimeId;
        }

        @Override
        public boolean isComponentBased() {
            return false;
        }
    }

    private static final class UnknownItemDefinitionRegistry implements DefinitionRegistry<ItemDefinition> {
        @Override
        public ItemDefinition getDefinition(int runtimeId) {
            if (runtimeId == 0) {
                return ItemDefinition.AIR;
            }
            return UnknownItemDefinition.fromRuntimeId(runtimeId);
        }

        /**
         * Name lookups reach here for recipes that arrive before the item registry does. The interface
         * default throws, which would fail the whole packet; keeping the name is enough for it to
         * re-encode unchanged.
         */
        @Override
        public ItemDefinition getDefinition(String identifier) {
            return UnknownItemDefinition.fromIdentifier(identifier);
        }

        @Override
        public boolean isRegistered(ItemDefinition definition) {
            return definition != null;
        }
    }

    private record CameraPresetDefinition(String identifier, int runtimeId) implements NamedDefinition {
        private static CameraPresetDefinition from(CameraPreset preset, int runtimeId) {
            return new CameraPresetDefinition(preset.getIdentifier(), runtimeId);
        }

        @Override
        public String getIdentifier() {
            return identifier;
        }

        @Override
        public int getRuntimeId() {
            return runtimeId;
        }
    }
}
