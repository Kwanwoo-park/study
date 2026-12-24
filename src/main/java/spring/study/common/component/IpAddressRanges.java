package spring.study.common.component;

import org.springframework.security.web.util.matcher.IpAddressMatcher;

import java.util.List;

/** Literal IPs and non-wildcard CIDRs configured for a single purpose. */
final class IpAddressRanges {
    private final List<IpAddressMatcher> ranges;

    IpAddressRanges(String property, List<String> entries) {
        ranges = entries.stream().map(String::strip).filter(entry -> !entry.isEmpty())
                .map(entry -> matcher(property, entry)).toList();
    }

    boolean isEmpty() {
        return ranges.isEmpty();
    }

    boolean contains(String address) {
        return address != null && ranges.stream().anyMatch(range -> range.matches(address));
    }

    private static IpAddressMatcher matcher(String property, String entry) {
        String[] parts = entry.split("/", 2);
        String address = ClientIpResolver.canonicalAddress(parts[0]);
        if (address == null || (parts.length == 2 && (!parts[1].matches("[0-9]{1,3}")
                || Integer.parseInt(parts[1]) < 1 || Integer.parseInt(parts[1]) > (address.contains(":") ? 128 : 32)))) {
            throw new IllegalArgumentException(property + " must contain specific IPs or CIDRs");
        }
        return new IpAddressMatcher(parts.length == 1 ? address : address + "/" + parts[1]);
    }
}
