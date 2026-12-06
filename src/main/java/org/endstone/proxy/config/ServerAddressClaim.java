package org.endstone.proxy.config;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reduces the {@code ServerAddress} a client claims to a plain {@code host[:port]}.
 *
 * <p>NetherNet clients send {@code https://play.example.com:19132:19132}, with a scheme and the port
 * twice, and sometimes {@code :0}. Read as a bare IPv6 literal that matches no forced host.</p>
 */
public final class ServerAddressClaim {
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*://");
    private static final Pattern HOST_WITH_PORTS =
            Pattern.compile("^([^:\\[\\]/]*[.g-zG-Z_-][^:\\[\\]/]*)(:\\d*)+$");

    private ServerAddressClaim() {
    }

    public static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        Matcher scheme = SCHEME.matcher(value);
        if (scheme.find()) {
            value = value.substring(scheme.end());
        }
        int slash = value.indexOf('/');
        if (slash >= 0) {
            value = value.substring(0, slash);
        }
        if (HOST_WITH_PORTS.matcher(value).matches()) {
            int first = value.indexOf(':');
            int end = first + 1;
            while (end < value.length() && Character.isDigit(value.charAt(end))) {
                end++;
            }
            return value.substring(0, end);
        }
        return value;
    }
}
