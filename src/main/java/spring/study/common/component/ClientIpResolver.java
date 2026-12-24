package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;

public final class ClientIpResolver {
    public static final String RESOLVED_ADDRESS = ClientIpResolver.class.getName() + ".resolvedAddress";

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

        String[] parts = value.split("\\.", -1);

        if (parts.length != 4)
            return false;

        for (String part : parts) {
            if (!part.matches("\\d{1,3}"))
                return false;

            if (Integer.parseInt(part) > 255)
                return false;
        }

        return true;
    }

    public static boolean isLocalNetworkAddress(String ipAddress) {
        try {
            InetAddress address = InetAddress.getByName(ipAddress);

            return address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || isUniqueLocalIpv6(address);
        } catch (Exception exception) {
            return false;
        }
    }

    private static boolean isUniqueLocalIpv6(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }
}
