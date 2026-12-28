package org.endstone.proxy.listener;

import org.endstone.proxy.auth.AuthData;
import org.endstone.proxy.auth.ClientLogin;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.endstone.proxy.frontend.FrontendSkin;
import org.jose4j.json.internal.json_simple.JSONArray;
import org.jose4j.json.internal.json_simple.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Builds the Bedrock client-data claim used for a direct frontend login.
 *
 * <p>This has to look like a real client's login to the backend, not merely carry an identity. A
 * Bedrock server validates the client data and, when the skin block is missing, answers with a packet
 * violation warning and then simply stops advancing the login: the encryption handshake never
 * completes and the join times out with no useful error anywhere. An earlier version of this class
 * sent identity fields only, which is exactly the shape that fails.
 *
 * <p>The field set mirrors what a real 1.26 client sends. A direct frontend has no Xbox account, no
 * device and no cosmetics, so every value here is either a stable derived identifier or a neutral
 * default, and the skin is generated rather than taken from any client or asset.
 */
final class FrontendClientData {
    /**
     * {@code BuildPlatform::Win32}, the platform a direct frontend claims to be.
     *
     * <p>A direct frontend is not running a Bedrock client at all, so no value here is true; what
     * matters is that the backend still recognises it. Win32 is the desktop platform current
     * releases ship, and it is what a real 1.26.44 client on a PC sends.
     */
    private static final int DEVICE_OS_WIN32 = 8;

    /** Classic Bedrock skin dimensions. Four bytes per pixel, straight RGBA. */
    private static final int SKIN_WIDTH = 64;
    private static final int SKIN_HEIGHT = 64;

    /** A neutral opaque skin, generated so no image asset is embedded or copied. */
    private static final String SKIN_DATA = generateSkin();

    private static final String SKIN_RESOURCE_PATCH = base64(
            "{\"geometry\":{\"default\":\"geometry.humanoid.custom\"}}");
    /** The same, with three-pixel arms: what a slim Java skin is drawn with. */
    private static final String SLIM_RESOURCE_PATCH = base64(
            "{\"geometry\":{\"default\":\"geometry.humanoid.customSlim\"}}");
    private static final String SKIN_GEOMETRY_DATA = base64("{}");
    private static final String SKIN_GEOMETRY_ENGINE_VERSION = base64("1.14.0");

    private FrontendClientData() {
    }

    @SuppressWarnings("unchecked")
    static JSONObject create(
            FrontendDescriptor descriptor,
            FrontendOpenRequest request,
            FrontendIdentityData identity,
            AuthData authData
    ) {
        JSONObject data = new JSONObject();

        // Identity and device. Derived from the authenticated account so they stay stable per player.
        // DeviceOS is a BuildPlatform ordinal and the backend reads it through a schema that only
        // knows the platforms still shipping. A retired one - 0 Unknown, 5 GearVR, 6 Hololens,
        // 7 Win10, 10 TVOS, 14 WindowsPhone - is not an unknown field the reader skips: it fails the
        // whole ConnectionRequest, and the backend answers "Connection Request invalid. readNoHeader
        // failed! packetId: 1" and stops advancing the login, which looks exactly like a malformed
        // packet rather than a rejected value. Win32 is what a desktop client on a current release
        // actually sends. See DEVICE_OS_WIN32.
        data.put("DeviceOS", DEVICE_OS_WIN32);
        data.put("DeviceModel", ClientLogin.DIRECT_FRONTEND_DEVICE + descriptor.id());
        data.put("DeviceId", identity.deviceId().toString());
        data.put("ClientRandomId", identity.clientRandomId());
        data.put("SelfSignedId", authData.xuid().isEmpty() ? identity.deviceId().toString() : "");
        data.put("PlatformType", 0);
        // A direct frontend has no Xbox/PlayFab identity to assert. Never derive one from its UUID.
        data.put("PlayFabId", "");
        data.put("PlatformOnlineId", "");
        data.put("PlatformOfflineId", "");
        data.put("ThirdPartyName", authData.displayName());
        data.put("ThirdPartyNameOnly", true);

        // Session context.
        data.put("LanguageCode", request.locale());
        data.put("GameVersion", descriptor.canonicalProtocol().newestRelease());
        data.put("ServerAddress", request.virtualHost());

        // Skin. The backend rejects a login without a coherent skin block. A frontend that knows what
        // its player looks like says so; everyone else gets the generated one.
        FrontendSkin skin = request.skin();
        data.put("SkinId", "endlink-" + descriptor.id() + "-" + identity.deviceId()
                + (skin == null ? "" : "-" + Integer.toHexString(skin.hashCode())));
        data.put("SkinData", skin == null ? SKIN_DATA : Base64.getEncoder().encodeToString(skin.rgba()));
        data.put("SkinImageWidth", skin == null ? SKIN_WIDTH : skin.width());
        data.put("SkinImageHeight", skin == null ? SKIN_HEIGHT : skin.height());
        data.put("SkinResourcePatch", skin != null && skin.slim() ? SLIM_RESOURCE_PATCH : SKIN_RESOURCE_PATCH);
        // A classic skin names the built-in humanoid geometry in its patch and carries no geometry of
        // its own: "{}" is a custom geometry with nothing in it, which a client fails to build and
        // draws a default skin in its place.
        data.put("SkinGeometryData", skin == null ? SKIN_GEOMETRY_DATA : "");
        data.put("SkinGeometryDataEngineVersion", SKIN_GEOMETRY_ENGINE_VERSION);
        data.put("SkinAnimationData", "");
        data.put("AnimatedImageData", new JSONArray());
        data.put("SkinColor", "#0");
        data.put("ArmSize", skin != null && skin.slim() ? "slim" : "wide");
        data.put("PersonaSkin", false);
        data.put("PersonaPieces", new JSONArray());
        data.put("PieceTintColors", new JSONArray());
        data.put("PremiumSkin", false);
        data.put("TrustedSkin", true);
        data.put("OverrideSkin", false);

        // Cape. A direct frontend never has one, but the fields must still be present.
        data.put("CapeId", "");
        data.put("CapeData", "");
        data.put("CapeImageWidth", 0);
        data.put("CapeImageHeight", 0);
        data.put("CapeOnClassicSkin", false);

        // Client capabilities and preferences.
        data.put("CurrentInputMode", 1);
        data.put("DefaultInputMode", 1);
        data.put("UIProfile", 0);
        data.put("GuiScale", 0);
        data.put("GraphicsMode", 1);
        data.put("MaxViewDistance", 32);
        data.put("MemoryTier", 4);
        data.put("FilterProfanity", false);
        data.put("IsEditorMode", false);
        // What a current client says about the editor instead of IsEditorMode, and what a stricter
        // backend requires: PowerNukkitX reads both as mandatory and, finding either missing,
        // throws the whole client data away - which it reports as disconnectionScreen.invalidSkin,
        // however valid the skin. BDS never looked, which is how a direct frontend joined every
        // BDS backend and no PowerNukkitX one. A player who is not in the editor sends false and 0.
        data.put("ClientIsEditorCapable", false);
        data.put("ClientEditorConnectionIntent", 0);
        // The frontend translates chunks itself, so the backend must send real chunk data.
        data.put("CompatibleWithClientSideChunkGen", false);

        return data;
    }

    /**
     * Generates a plain opaque skin of the classic size. The pixels are a flat neutral tone: a direct
     * frontend has no cosmetics to represent, and generating the bytes avoids embedding any artwork.
     */
    private static String generateSkin() {
        byte[] pixels = new byte[SKIN_WIDTH * SKIN_HEIGHT * 4];
        for (int index = 0; index < pixels.length; index += 4) {
            pixels[index] = (byte) 0x8f;
            pixels[index + 1] = (byte) 0x8f;
            pixels[index + 2] = (byte) 0x8f;
            pixels[index + 3] = (byte) 0xff;
        }
        return Base64.getEncoder().encodeToString(pixels);
    }

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
