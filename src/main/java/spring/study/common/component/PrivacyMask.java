package spring.study.common.component;

import java.net.InetAddress;
import java.net.UnknownHostException;

public final class PrivacyMask {
    private PrivacyMask() {}

    public static String email(String address) {
        if (address == null || address.indexOf('@') < 1) return "미확인";
        return address.substring(0, address.offsetByCodePoints(0, 1)) + "***" + address.substring(address.lastIndexOf('@'));
    }

    public static String ip(String address) {
        if (address == null || address.isBlank()) return "UNKNOWN";
        if (address.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) {
            return address.substring(0, address.lastIndexOf('.') + 1) + "*";
        }
        if (address.contains(":") && address.matches("[0-9a-fA-F:.]{2,45}")) {
            try {
                InetAddress parsed = InetAddress.getByName(address);
                if (parsed.getAddress().length == 4) return ip(parsed.getHostAddress());
                String[] parts = parsed.getHostAddress().split(":");
                return String.join(":", parts[0], parts[1], parts[2], parts[3]) + ":*";
            } catch (UnknownHostException ignored) {
                // Never return an unrecognised value verbatim.
            }
        }
        return "UNKNOWN";
    }
}
