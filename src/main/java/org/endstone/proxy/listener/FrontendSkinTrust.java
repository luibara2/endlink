package org.endstone.proxy.listener;

import org.cloudburstmc.protocol.bedrock.data.skin.SerializedSkin;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The skins the proxy itself supplied for direct-frontend players, so Bedrock clients are told to
 * draw them.
 *
 * <p>A Bedrock client hides every skin its server did not mark trusted when "Only Allow Trusted
 * Skins" is on, which it is by default - and an offline-mode backend never marks one, because it
 * has nothing to verify it against. A direct frontend's player therefore reached every Bedrock
 * player as the default skin, whatever pixels were sent. Here the proxy vouches for exactly the
 * skins it put in client data itself: a Java player's own skin, fetched from Mojang's texture host
 * by the frontend. It is matched by the name the backend lists the player under <em>and</em> the
 * exact pixels, so a Bedrock player cannot borrow the mark by naming a skin id or copying a name.
 */
public final class FrontendSkinTrust {
    private static final Map<String, byte[]> SUPPLIED = new ConcurrentHashMap<>();
    /** What has been said about each player, so it is said once rather than per player list. */
    private static final java.util.Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    private FrontendSkinTrust() {
    }

    static void register(String backendName, byte[] rgba) {
        SUPPLIED.put(backendName, rgba.clone());
    }

    static void unregister(String backendName) {
        SUPPLIED.remove(backendName);
        REPORTED.removeIf(line -> line.startsWith(backendName + " "));
    }

    /**
     * The skin with its trusted mark set when it is exactly one the proxy supplied for this player,
     * and otherwise the skin unchanged.
     */
    public static SerializedSkin vouch(String backendName, SerializedSkin skin) {
        if (backendName == null || skin == null || skin.isTrusted() || skin.getSkinData() == null) {
            return skin;
        }
        byte[] supplied = SUPPLIED.get(backendName);
        if (supplied == null) {
            return skin;
        }
        if (!Arrays.equals(supplied, skin.getSkinData().getImage())) {
            if (REPORTED.add(backendName + " differs")) {
                System.out.printf("Not vouching for %s's skin: the backend relayed %d bytes that are not the %d"
                        + " the proxy supplied.%n", backendName, skin.getSkinData().getImage().length, supplied.length);
            }
            return skin;
        }
        if (REPORTED.add(backendName + " vouched")) {
            System.out.printf("Vouching for %s's skin, which the proxy supplied, so Bedrock clients draw it.%n",
                    backendName);
        }
        try {
            return copyTrusted(skin);
        } catch (RuntimeException invalid) {
            // The builder validates what it is given, and a relay must never fail on a skin.
            return skin;
        }
    }

    private static SerializedSkin copyTrusted(SerializedSkin skin) {
        return SerializedSkin.builder()
                .skinId(skin.getSkinId())
                .playFabId(skin.getPlayFabId())
                .geometryName(skin.getGeometryName())
                .skinResourcePatch(skin.getSkinResourcePatch())
                .skinData(skin.getSkinData())
                .animations(skin.getAnimations())
                .capeData(skin.getCapeData())
                .geometryData(skin.getGeometryData())
                .geometryDataEngineVersion(skin.getGeometryDataEngineVersion())
                .animationData(skin.getAnimationData())
                .premium(skin.isPremium())
                .persona(skin.isPersona())
                .capeOnClassic(skin.isCapeOnClassic())
                .primaryUser(skin.isPrimaryUser())
                .capeId(skin.getCapeId())
                .fullSkinId(skin.getFullSkinId())
                .armSize(skin.getArmSize())
                .skinColor(skin.getSkinColor())
                .color(skin.getColor())
                .personaPieces(skin.getPersonaPieces())
                .tintColors(skin.getTintColors())
                .overridingPlayerAppearance(skin.isOverridingPlayerAppearance())
                .trusted(true)
                .profileHash(skin.getProfileHash())
                .build();
    }
}
