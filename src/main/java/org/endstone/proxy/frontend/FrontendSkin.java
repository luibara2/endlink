package org.endstone.proxy.frontend;

import java.util.Arrays;

/**
 * A skin a direct frontend supplies for its player, as the pixels Bedrock sends in client data.
 *
 * <p>Without one the player joins in a generated plain skin. A frontend that knows what its player
 * looks like - a Java player's own Mojang skin - passes it here, and every Bedrock player sees it.
 *
 * @param rgba   straight RGBA, four bytes a pixel, rows top to bottom
 * @param width  64, or 128 for a high-resolution skin
 * @param height the same as the width: a 64x32 legacy skin is converted to 64x64 before it gets here
 * @param slim   whether the arms are three pixels wide rather than four
 */
public record FrontendSkin(byte[] rgba, int width, int height, boolean slim) {
    public FrontendSkin {
        if (rgba == null) {
            throw new IllegalArgumentException("rgba cannot be null");
        }
        if (!((width == 64 && height == 64) || (width == 128 && height == 128))) {
            throw new IllegalArgumentException("a skin is 64x64 or 128x128, not " + width + "x" + height);
        }
        if (rgba.length != width * height * 4) {
            throw new IllegalArgumentException("rgba holds " + rgba.length + " bytes for a "
                    + width + "x" + height + " skin");
        }
        rgba = rgba.clone();
    }

    @Override
    public byte[] rgba() {
        return rgba.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof FrontendSkin skin
                && width == skin.width && height == skin.height && slim == skin.slim
                && Arrays.equals(rgba, skin.rgba);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(rgba) + width * 7 + height * 3 + (slim ? 1 : 0);
    }

    @Override
    public String toString() {
        return "FrontendSkin[" + width + "x" + height + (slim ? ", slim" : "") + "]";
    }
}
