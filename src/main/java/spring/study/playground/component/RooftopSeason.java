package spring.study.playground.component;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.playground.entity.RoofRecord;
import spring.study.playground.repository.PlaygroundAvatarRepository;
import spring.study.playground.repository.RoofRecordRepository;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class RooftopSeason {
    private final RoofRecordRepository records;
    private final PlaygroundAvatarRepository owners;
    private final RooftopRoom room;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RoofLeaders leaderboard;

    public record Rank(String name, long wins, boolean mine) {}
    public record Table(String month, List<Rank> leaders, List<Rank> winners, long visits, boolean crown) {}

    @Transactional(readOnly = true)
    public Table table(long viewer) {
        YearMonth month = YearMonth.from(ServiceTime.today());
        return new Table(month.toString(), ranks(viewer, month, 10), ranks(viewer, month.minusMonths(1), 3),
                records.countByMember_IdAndResult(viewer, "visit"), records.existsByMember_IdAndResult(viewer, "season"));
    }

    private List<Rank> ranks(long viewer, YearMonth month, int limit) {
        if (leaderboard != null) return leaderboard.top("season:" + month,month.atDay(1).atStartOfDay(),
                        month.plusMonths(1).atDay(1).atStartOfDay(),limit).stream()
                .map(r -> new Rank(r.name(),r.wins(),r.id()==viewer)).toList();
        return leaders(month, limit).stream()
                .map(r -> new Rank(r.getName(), r.getWins(), r.getPlayer() == viewer)).toList();
    }

    private List<RoofRecordRepository.Leader> leaders(YearMonth month, int limit) {
        return records.weekly(month.atDay(1).atStartOfDay(), month.plusMonths(1).atDay(1).atStartOfDay(),
                PageRequest.of(0, limit));
    }

    // Also catch up after downtime at the month boundary. Lock in member order like match rewards.
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 10 0 1 * *", zone = "Asia/Seoul")
    @Transactional
    public void award() {
        LocalDateTime now = ServiceTime.now();
        YearMonth previous = YearMonth.from(now).minusMonths(1);
        leaders(previous, 3).stream().map(RoofRecordRepository.Leader::getPlayer).sorted().forEach(id -> {
            Optional<Member> owner = owners.lockOwner(id);
            String key = id + ":season:" + previous;
            if (owner.isPresent() && !records.existsById(key))
                records.save(new RoofRecord(key, owner.get(), now, "season", 0));
        });
    }

    public List<?> watch(long viewer) { return room.matches(viewer); }
}
