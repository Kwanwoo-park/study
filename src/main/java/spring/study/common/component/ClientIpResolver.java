package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

public final class ClientIpResolver {
    public static final String RESOLVED_ADDRESS = ClientIpResolver.class.getName() + ".resolvedAddress";

    private static final Pattern OCTET = Pattern.compile("[0-9]{1,3}");

    public static String resolve(HttpServletRequest request) {
        if (request == null) return "UNKNOWN";
        if (request.getAttribute(RESOLVED_ADDRESS) instanceof IpBlockClientAddress.Origin origin) {
            return origin.address() == null ? "UNKNOWN" : origin.address();
        }
        // Without the IP filter there is no trusted-proxy configuration.
        String peer = canonicalAddress(request.getRemoteAddr());
        return peer == null ? "UNKNOWN" : peer;
    }

    public static String canonicalAddress(String value) {
        if (value == null || value.isBlank())
            return null;

        String normalized = value.strip();

        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }

        if (!isIpLiteral(normalized)) return null;

        try {
            return InetAddress.getByName(normalized).getHostAddress();
        } catch (UnknownHostException exception) {
            return null;
        }
    }

    private static boolean isIpLiteral(String value) {
        if (value.indexOf(':') >= 0)
            return value.matches("[0-9a-fA-F:.]+");

        return isIpv4Literal(value);
    }

    public static boolean isIpv4Literal(String value) {
        if (value == null) return false;
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) return false;

        for (String part : parts) {
            if (!OCTET.matcher(part).matches() || Integer.parseInt(part) > 255) return false;
        }
        return true;
    }

}
