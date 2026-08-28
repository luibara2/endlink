package org.endstone.proxy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The version line has to be readable in every context the proxy starts in, and reading it must
 * never be a reason not to start. These run from loose classes rather than a jar, so they pin the
 * unpackaged answer — the packaged one is checked by reading a built jar back, which is what
 * {@code standaloneJar} produces and what the deployment host runs.
 */
class ProxyVersionTest {

    @Test
    void reportsSomethingUsableWithoutAManifest() {
        // No jar here, so there is no manifest to read and no version to find. Saying so is the
        // point: a build running from loose classes is a real state, and naming it "dev" is more
        // honest than printing a number that came from nowhere.
        assertEquals(ProxyVersion.UNVERSIONED, ProxyVersion.version());
        assertEquals(ProxyVersion.UNVERSIONED, ProxyVersion.pluginApiVersion());
    }

    @Test
    void neverReturnsNullOrBlank() {
        // These go straight into a printf on the startup path. A null here prints "null" into the
        // first line of every log; a throw stops the proxy booting over a cosmetic string.
        for (String value : new String[]{ProxyVersion.version(), ProxyVersion.pluginApiVersion()}) {
            assertNotNull(value);
            assertFalse(value.isBlank());
        }
    }

    @Test
    void describesItselfInOneReadableLine() {
        String described = ProxyVersion.describe();

        assertTrue(described.startsWith("Endlink "), described);
        assertTrue(described.contains(ProxyVersion.version()), described);
        assertTrue(described.contains("plugin API"), described);
        assertFalse(described.contains("\n"), "the startup line must stay one line: " + described);
    }

    @Test
    void theUnversionedMarkerIsNotMistakableForAVersion() {
        // If this ever became "0" or "unknown 0.0.0", a log reader could take it for a real build.
        assertFalse(ProxyVersion.UNVERSIONED.chars().anyMatch(Character::isDigit),
                "the unpackaged marker must contain no digits");
    }
}
