package org.endstone.proxy.listener;

import org.endstone.proxy.frontend.AuthenticatedFrontendIdentity;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.endstone.proxy.frontend.FrontendSkin;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.jose4j.json.internal.json_simple.JSONObject;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a direct frontend's player looks like to the backend. */
final class FrontendClientDataTest {
    private static final FrontendDescriptor DESCRIPTOR =
            new FrontendDescriptor("java", CanonicalProtocol.V1_26_40, "*");
    private static final AuthenticatedFrontendIdentity ACCOUNT =
            new AuthenticatedFrontendIdentity(UUID.fromString("12345678-1234-5678-9abc-def012345678"), "Player");

    @Test
    void aSuppliedSkinIsTheOneTheBackendIsGiven() {
        byte[] pixels = new byte[64 * 64 * 4];
        for (int index = 0; index < pixels.length; index++) {
            pixels[index] = (byte) index;
        }
        JSONObject data = create(new FrontendSkin(pixels, 64, 64, true));

        assertArrayEquals(pixels, Base64.getDecoder().decode((String) data.get("SkinData")));
        assertEquals(64, data.get("SkinImageWidth"));
        assertEquals(64, data.get("SkinImageHeight"));
        assertEquals("slim", data.get("ArmSize"));
        assertTrue(decode(data.get("SkinResourcePatch")).contains("geometry.humanoid.customSlim"));
        // No geometry of its own: "{}" is an empty custom geometry the client fails to build.
        assertEquals("", data.get("SkinGeometryData"));
    }

    @Test
    void noSkinIsTheGeneratedWideOne() {
        JSONObject plain = create(null);
        JSONObject skinned = create(new FrontendSkin(new byte[64 * 64 * 4], 64, 64, false));

        assertEquals("wide", plain.get("ArmSize"));
        assertTrue(decode(plain.get("SkinResourcePatch")).contains("\"geometry.humanoid.custom\""));
        // The id names the skin, so a player who changes skin is not drawn from a cached old one.
        assertNotEquals(plain.get("SkinId"), skinned.get("SkinId"));
    }

    @Test
    void aSkinOfTheWrongShapeIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new FrontendSkin(new byte[64 * 32 * 4], 64, 32, false));
        assertThrows(IllegalArgumentException.class, () -> new FrontendSkin(new byte[10], 64, 64, false));
    }

    @Test
    void theProxyVouchesOnlyForTheExactSkinItSuppliedUnderThatName() {
        byte[] pixels = new byte[64 * 64 * 4];
        pixels[5] = 9;
        FrontendSkinTrust.register("_Java", pixels);
        try {
            org.cloudburstmc.protocol.bedrock.data.skin.SerializedSkin relayed = untrusted(pixels);
            assertTrue(FrontendSkinTrust.vouch("_Java", relayed).isTrusted(), "its own skin is drawn");
            assertEquals(relayed.getSkinId(), FrontendSkinTrust.vouch("_Java", relayed).getSkinId());
            assertTrue(!FrontendSkinTrust.vouch("Bedrock", relayed).isTrusted(), "not under another name");
            byte[] other = pixels.clone();
            other[6] = 1;
            assertTrue(!FrontendSkinTrust.vouch("_Java", untrusted(other)).isTrusted(), "not other pixels");
        } finally {
            FrontendSkinTrust.unregister("_Java");
        }
        assertTrue(!FrontendSkinTrust.vouch("_Java", untrusted(pixels)).isTrusted(), "not once they left");
    }

    private static org.cloudburstmc.protocol.bedrock.data.skin.SerializedSkin untrusted(byte[] pixels) {
        return org.cloudburstmc.protocol.bedrock.data.skin.SerializedSkin.builder()
                .skinId("id")
                .skinData(org.cloudburstmc.protocol.bedrock.data.skin.ImageData.of(64, 64, pixels))
                .skinResourcePatch("{\"geometry\":{\"default\":\"geometry.humanoid.custom\"}}")
                .geometryData("")
                .trusted(false)
                .build();
    }

    private static JSONObject create(FrontendSkin skin) {
        FrontendOpenRequest request = new FrontendOpenRequest(
                ACCOUNT, InetSocketAddress.createUnresolved("client.example", 25565), "", "en_US", skin);
        FrontendIdentityData identity = FrontendIdentityData.derive(DESCRIPTOR, ACCOUNT);
        return FrontendClientData.create(DESCRIPTOR, request, identity,
                new org.endstone.proxy.auth.AuthData(identity.displayName(), ACCOUNT.accountId(), "", identity.principalId()));
    }

    private static String decode(Object base64) {
        return new String(Base64.getDecoder().decode((String) base64), StandardCharsets.UTF_8);
    }
}
