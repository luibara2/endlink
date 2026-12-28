package org.endstone.proxy.auth;

import org.jose4j.json.internal.json_simple.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ClientLoginTest {
    @Test
    void anOrdinaryClientCannotCallItselfADirectFrontend() {
        assertEquals("", device("Endlink direct frontend java"));
        assertEquals("", device(" endlink DIRECT frontend"));
        assertEquals("iPhone15,2", device("iPhone15,2"));
    }

    private static Object device(String claimed) {
        return ClientLogin.withoutFrontendClaim(new JSONObject(Map.of("DeviceModel", claimed))).get("DeviceModel");
    }
}
