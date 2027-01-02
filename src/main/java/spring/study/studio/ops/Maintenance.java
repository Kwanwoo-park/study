package spring.study.studio.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import spring.study.common.time.ServiceTime;
import java.time.*;
import java.util.List;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@Service
@RequiredArgsConstructor
public class Maintenance {
    private final OpsStore store;
    public record Plan(String message,LocalDateTime start,LocalDateTime end,boolean active) {}
    private static final Plan OFF=new Plan("",null,null,false);
    private volatile Plan plan=OFF;

    public Plan current() {
        Plan p = plan;
        LocalDateTime now = ServiceTime.now();
        if (p.end==null || !now.isBefore(p.end)) return OFF;
        return new Plan(p.message,p.start,p.end,!now.isBefore(p.start));
    }

    public synchronized void schedule(Plan value) {
        if (value!=null) {
            LocalDateTime now = ServiceTime.now();
            require(value.start!=null && value.end!=null && value.start.isBefore(value.end)
                    && value.end.isAfter(now) && value.end.isBefore(now.plusYears(1)),"점검 시작과 종료를 확인해 주세요.");
            store.maintenance(text(value.message,200),epoch(value.start),epoch(value.end));
        } else store.maintenance("",0,0);
        reload();
    }

    private long epoch(LocalDateTime value) { return value.atZone(ServiceTime.ZONE).toEpochSecond(); }
    private LocalDateTime time(long seconds) { return LocalDateTime.ofInstant(Instant.ofEpochSecond(seconds),ServiceTime.ZONE); }

    @EventListener(ApplicationReadyEvent.class)
    public void ready() { reload(); }

    @Scheduled(fixedDelay=15000,initialDelay=15000)
    public synchronized void reload() {
        List<OpsStore.Event> rows = store.list("maintenance",1);
        if (rows.isEmpty() || rows.get(0).amount()==0) { plan=OFF;return; }
        OpsStore.Event row = rows.get(0);
        plan=new Plan(row.label(),time(row.amount()),time(row.latency()),false);
    }
}
