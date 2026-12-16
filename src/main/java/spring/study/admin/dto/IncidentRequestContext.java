package spring.study.admin.dto;

public record IncidentRequestContext(String method, String path, String ipAddress, String blockDecision) {
    public IncidentRequestContext(String method, String path, String ipAddress) {
        this(method, path, ipAddress, null);
    }
}
