package org.endstone.proxy;

import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * What this build calls itself, read from the jar it is running out of.
 *
 * <p>Exists because a proxy log could not previously answer "which Endlink is this?". Two of them
 * run side by side on the deployment host — a released one and a development one — and a log with no
 * version in it cannot tell you which produced it. That is the question every other question waits
 * behind when a report arrives: a fix confirmed against the wrong jar is worse than no confirmation.
 *
 * <p>The values come from the manifest {@code tasks.withType&lt;Jar&gt;} writes, so they follow
 * {@code project.version} automatically and cannot drift from it the way a hardcoded constant does.
 *
 * <p>Running from loose classes — the test suite, {@code gradlew run} — there is no manifest, and
 * this reports {@value #UNVERSIONED} rather than inventing a number. That is a real state worth
 * naming: it means the thing running was not built as a distributable jar.
 */
public final class ProxyVersion {

    /** What an unpackaged build reports. Not a version, and deliberately not shaped like one. */
    public static final String UNVERSIONED = "dev";

    private static final String VERSION = readAttribute("Implementation-Version");
    private static final String PLUGIN_API = readAttribute("Endlink-Plugin-API-Version");

    private ProxyVersion() {
    }

    /** The build's version, or {@value #UNVERSIONED} when it is not running from a built jar. */
    public static String version() {
        return VERSION == null ? UNVERSIONED : VERSION;
    }

    /** The plugin contract this build implements, or {@value #UNVERSIONED} outside a built jar. */
    public static String pluginApiVersion() {
        return PLUGIN_API == null ? UNVERSIONED : PLUGIN_API;
    }

    /** One line naming the build, for the startup log. */
    public static String describe() {
        return "Endlink " + version() + " (plugin API " + pluginApiVersion() + ")";
    }

    /**
     * Reads one manifest attribute of <em>this</em> jar.
     *
     * <p>Deliberately not {@code getResource("/META-INF/MANIFEST.MF")}: on a classpath with several
     * jars that returns whichever one happens to come first, which on a fat jar's runtime classpath
     * is not reliably ours. Resolving this class's own location and reading the manifest beside it
     * asks the only question that has one answer.
     */
    private static String readAttribute(String name) {
        Package self = ProxyVersion.class.getPackage();
        if (self != null && "Implementation-Version".equals(name)) {
            String packaged = self.getImplementationVersion();
            if (packaged != null && !packaged.isBlank()) {
                return packaged;
            }
        }
        try {
            URL location = ProxyVersion.class.getResource("ProxyVersion.class");
            if (location == null || !"jar".equals(location.getProtocol())) {
                return null;
            }
            String spec = location.toString();
            int separator = spec.indexOf("!/");
            if (separator < 0) {
                return null;
            }
            URI manifest = URI.create(spec.substring(0, separator + 2) + JarFile.MANIFEST_NAME);
            try (InputStream stream = manifest.toURL().openStream()) {
                String value = new Manifest(stream).getMainAttributes().getValue(name);
                return value == null || value.isBlank() ? null : value;
            }
        } catch (Exception readingTheManifestIsNeverWorthFailingStartupFor) {
            // A missing or unreadable manifest is a cosmetic problem. Refusing to start over it
            // would turn "the log does not say which build this is" into "the proxy does not run".
            return null;
        }
    }
}
