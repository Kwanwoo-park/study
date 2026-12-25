package spring.study.admin.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.admin.repository.SystemIncidentRepository;
import java.time.LocalDateTime;

@Component
@Slf4j
public class IncidentPrivacy {
    private final SystemIncidentRepository incidents;
    private final int days;

    public IncidentPrivacy(SystemIncidentRepository incidents,
                           @Value("${security.incident.ip-retention-days:30}") int days) {
        if (days < 1) throw new IllegalArgumentException("IP 보존 일수는 1 이상이어야 합니다.");
        this.incidents = incidents;
        this.days = days;
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 3600000)
    public void purge() {
        int removed = incidents.expireAddresses(LocalDateTime.now().minusDays(days));
        if (removed > 0) log.info("Expired incident addresses count={}", removed);
    }
}
