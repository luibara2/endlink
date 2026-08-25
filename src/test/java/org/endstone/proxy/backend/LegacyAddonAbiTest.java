package org.endstone.proxy.backend;

import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockSession;
import org.cloudburstmc.protocol.bedrock.codec.v2168.Bedrock_v2168;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.bedrock.packet.CameraPresetsPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemComponentPacket;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.packet.StartGamePacket;
import org.endstone.proxy.auth.ClientLogin;
import org.endstone.proxy.codec.CodecDefinitionState;
import org.endstone.proxy.listener.ListenerSession;
import org.endstone.proxy.palette.BackendPaletteStore;
import org.endstone.proxy.palette.ItemPaletteMapping;
import org.endstone.proxy.resource.BackendPackCache;
import org.endstone.proxy.resource.ProxyResourcePackRegistry;
import org.endstone.proxy.session.ProxySessionProfile;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Exact JVM descriptors retained for addons compiled against Endlink 0.4.1. */
final class LegacyAddonAbiTest {
    @Test
    void proxyConnectionRetainsRakNetConstructorAndAccessorDescriptors() throws Exception {
        Class<?>[] common = {
                ListenerSession.class,
                ProxySessionProfile.class,
                ClientLogin.class,
                KeyPair.class,
                LoginPacket.class,
                ProxyResourcePackRegistry.class
        };

        ProxyConnection.class.getConstructor(common);
        ProxyConnection.class.getConstructor(concat(common, BackendPaletteStore.class));
        ProxyConnection.class.getConstructor(concat(common, BackendPaletteStore.class, BackendPackCache.class));
        assertEquals(ListenerSession.class, ProxyConnection.class.getMethod("client").getReturnType());
    }

    @Test
    void definitionAndResourcePackHelpersRetainLegacyDescriptors() throws Exception {
        CodecDefinitionState.class.getMethod(
                "syncFromStartGame", BedrockSession.class, BedrockSession.class, StartGamePacket.class
        );
        CodecDefinitionState.class.getMethod(
                "syncFromItemComponents", BedrockSession.class, BedrockSession.class, ItemComponentPacket.class
        );
        CodecDefinitionState.class.getMethod(
                "installItemMapping", BedrockSession.class, BedrockSession.class, ItemPaletteMapping.class
        );
        CodecDefinitionState.class.getMethod(
                "syncFromCameraPresets", BedrockSession.class, BedrockSession.class, CameraPresetsPacket.class
        );
        ProxyResourcePackRegistry.class.getMethod("sendDataInfo", ListenerSession.class, UUID.class);
        ProxyResourcePackRegistry.class.getMethod("sendChunk", ListenerSession.class, UUID.class, int.class);
    }

    @Test
    void legacyItemDefinitionSyncRetainsItsOriginalRegistryBehavior() {
        EmbeddedChannel backendChannel = new EmbeddedChannel();
        EmbeddedChannel clientChannel = new EmbeddedChannel();
        BackendSession backend = session(backendChannel);
        BackendSession client = session(clientChannel);
        SimpleItemDefinition componentItem = new SimpleItemDefinition("example:component", 4321, true);
        ItemComponentPacket packet = new ItemComponentPacket();
        packet.getItems().add(componentItem);

        CodecDefinitionState.syncFromItemComponents(
                (BedrockSession) backend,
                (BedrockSession) client,
                packet
        );

        var backendDefinitions = backend.getPeer().getCodecHelper().getItemDefinitions();
        var clientDefinitions = client.getPeer().getCodecHelper().getItemDefinitions();
        assertSame(backendDefinitions, clientDefinitions);
        assertSame(ItemDefinition.AIR, backendDefinitions.getDefinition("minecraft:air"));
        assertEquals("minecraft:empty", backendDefinitions.getDefinition("minecraft:empty").getIdentifier());
        assertSame(componentItem, backendDefinitions.getDefinition(4321));

        backendChannel.finishAndReleaseAll();
        clientChannel.finishAndReleaseAll();
    }

    private static BackendSession session(EmbeddedChannel channel) {
        channel.pipeline().addLast(BedrockPacketCodec.NAME, new BedrockPacketCodec_v3());
        BedrockPeer peer = new BedrockPeer(channel, BackendSession::new);
        BackendSession session = new BackendSession(peer, 0);
        session.setCodec(Bedrock_v2168.CODEC);
        return session;
    }

    private static Class<?>[] concat(Class<?>[] prefix, Class<?>... suffix) {
        Class<?>[] result = new Class<?>[prefix.length + suffix.length];
        System.arraycopy(prefix, 0, result, 0, prefix.length);
        System.arraycopy(suffix, 0, result, prefix.length, suffix.length);
        return result;
    }
}
