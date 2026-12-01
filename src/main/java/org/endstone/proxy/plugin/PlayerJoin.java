package org.endstone.proxy.plugin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public record PlayerJoin(
        String name,
        String xuid,
        UUID identity,
        String address,
        String gameVersion,
        int protocolVersion,
        boolean bridged,
        Map<String, Object> clientData
) {
    public PlayerJoin {
        name = name == null ? "" : name;
        xuid = xuid == null ? "" : xuid;
        address = address == null ? "" : address;
        gameVersion = gameVersion == null ? "" : gameVersion;
        clientData = clientData == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(clientData));
    }

    public String string(String key) {
        Object value = clientData.get(key);
        return value == null ? "" : String.valueOf(value);
    }
}
