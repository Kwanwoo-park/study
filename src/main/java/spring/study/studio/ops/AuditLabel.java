package spring.study.studio.ops;

import java.util.regex.Pattern;

/** Both the native operations feed and the web history can contain legacy rows. */
final class AuditLabel {
    private static final Pattern ROUTE = Pattern.compile(
            "(?:POST|PUT|PATCH|DELETE) (?:/(?:[a-zA-Z][a-zA-Z0-9_-]*|\\{[a-zA-Z][a-zA-Z0-9_]*}))+/?");
    private static final Pattern IDENTIFIER = Pattern.compile("(?:id|[a-zA-Z]+Id)=[0-9]{1,18}");

    private AuditLabel() {}

    // OpsControls writes request templates. Exclude unexpected legacy labels and arbitrary metadata.
    static String display(String label) {
        if (label == null) return "요청 경로 미기록";
        String[] parts = label.split(" ");
        if (parts.length < 2) return "요청 경로 미기록";
        String route = parts[0] + " " + parts[1];
        if (!ROUTE.matcher(route).matches()) return "요청 경로 미기록";
        StringBuilder display = new StringBuilder(route);
        for (int i = 2; i < parts.length; i++) {
            String part = parts[i];
            String name = part.startsWith("name=") ? part.substring(5) : "";
            if (IDENTIFIER.matcher(part).matches() || part.equals("enabled=true") || part.equals("enabled=false")
                    || OpsControls.isAuditName(name)) {
                display.append(' ').append(part);
            }
        }
        return display.toString();
    }
}
