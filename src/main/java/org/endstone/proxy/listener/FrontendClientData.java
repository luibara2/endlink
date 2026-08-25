package org.endstone.proxy.listener;

import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.jose4j.json.internal.json_simple.JSONObject;

import java.math.BigInteger;
import java.util.Locale;

/** Builds the small, deterministic Bedrock client-data claim used for a direct frontend login. */
final class FrontendClientData {
    private FrontendClientData() {
    }

    @SuppressWarnings("unchecked")
    static JSONObject create(
            FrontendDescriptor descriptor,
            FrontendOpenRequest request,
            FrontendIdentityData identity
    ) {
        JSONObject data = new JSONObject();
        data.put("DeviceOS", 7);
        data.put("DeviceModel", "Endlink direct frontend " + descriptor.id());
        data.put("DeviceId", identity.deviceId().toString());
        data.put("ClientRandomId", identity.clientRandomId());
        data.put("SelfSignedId", identity.deviceId().toString());
        data.put("PlayFabId", new BigInteger(identity.xuid()).toString(16).toUpperCase(Locale.ROOT));
        data.put("LanguageCode", request.locale());
        data.put("GameVersion", descriptor.canonicalProtocol().newestRelease());
        data.put("ServerAddress", request.virtualHost());
        data.put("ThirdPartyName", identity.displayName());
        data.put("ThirdPartyNameOnly", true);
        data.put("PlatformOnlineId", "");
        return data;
    }
}
