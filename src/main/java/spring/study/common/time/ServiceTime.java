package spring.study.common.time;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** User-facing calendar days. Infrastructure timestamps and leases keep their own time base. */
public final class ServiceTime {
    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    public static final Clock CLOCK = Clock.system(ZONE);

    private ServiceTime() {}

    public static LocalDate today() {
        return LocalDate.now(CLOCK);
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(CLOCK);
    }
}
