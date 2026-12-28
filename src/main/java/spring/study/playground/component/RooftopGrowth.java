package spring.study.playground.component;

import spring.study.common.time.ServiceTime;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.RoofRecord;
import spring.study.playground.repository.PlaygroundAvatarRepository;
import spring.study.playground.repository.RoofRecordRepository;
import spring.study.playground.service.AvatarService;

import java.time.*;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class RooftopGrowth {
    private static final int LEVEL_XP = 50;
    private final RoofRecordRepository records;
    private final PlaygroundAvatarRepository owners;
    private final AvatarService avatars;
    private final RooftopRoom room;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RoofLeaders leaderboard;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private spring.study.common.cache.Rankings ranks;

    public record Match(String rival, String online, String element, String against, String result,
                        int turns, int xp, String date) {}
    public record Mastery(String element, long matches, long wins, long xp) {}
    public record Leader(String name, long wins) {}
    public record Progress(long xp, long level, boolean daily, List<Mastery> mastery,
                           List<Leader> weekly, List<Match> battles, List<Match> practice,
                           Map<Integer, AvatarLook> presets, boolean crown) {}

    @Transactional
    public Progress progress(long id) {
        LocalDateTime now = ServiceTime.now();
        LocalDateTime day = now.toLocalDate().atStartOfDay();
        String key = id + ":visit:" + day.toLocalDate();
        Member owner = owners.lockOwner(id).orElseThrow();
        if (!records.existsById(key)) records.save(new RoofRecord(key, owner, now, "visit", 10));
        long xp = records.experience(id);
        LocalDateTime monday = day.with(DayOfWeek.MONDAY);
        List<Mastery> mastery = records.mastery(id).stream()
                .map(row -> new Mastery(row.getElement(), row.getMatches(), row.getWins(), row.getXp())).toList();
        List<Leader> leaders = leaderboard != null ? leaderboard.top("week:" + monday,monday,monday.plusWeeks(1),10).stream()
                .map(row -> new Leader(row.name(),row.wins())).toList()
                : records.weekly(monday, monday.plusWeeks(1), PageRequest.of(0, 10)).stream()
                .map(row -> new Leader(row.getName(), row.getWins())).toList();
        return new Progress(xp, 1 + xp / LEVEL_XP, records.completed(id, day, day.plusDays(1)),
                mastery, leaders, history(id, false), history(id, true), avatars.outfits(id),
                records.existsByMember_IdAndResult(id, "season"));
    }

    private List<Match> history(long id, boolean practice) {
        return records.history(id, practice, PageRequest.of(0, 20)).stream()
                .map(r -> new Match(r.getOpponent(), room.onlineId(r.getOpponentId()), r.getElement(),
                        r.getOpponentElement(), r.getResult(), r.getTurns(), r.getXp(),
                        r.getPlayed().toLocalDate().toString())).toList();
    }

    @Transactional
    public void savePreset(long id, int slot, AvatarLook look) {
        checkReward(id, look);
        avatars.lockForEdit(id).store(slot, look);
    }

    public void checkReward(long id, AvatarLook look) {
        if ((look.accessory() == 5 || look.accessories().contains(5)) && !records.existsByMember_IdAndResult(id, "season")) {
            throw new IllegalArgumentException("기념 왕관은 보유한 회원만 착용할 수 있어요.");
        }
        if ((look.accessory() == 4 || look.accessories().contains(4)) && records.experience(id) < LEVEL_XP) {
            throw new IllegalArgumentException("빛 고리는 레벨 2부터 착용할 수 있어요.");
        }
    }

    @Transactional
    public void record(List<RooftopRoom.Outcome> match) {
        match.stream().sorted(Comparator.comparingLong(RooftopRoom.Outcome::member)).forEach(this::reward);
    }

    private void reward(RooftopRoom.Outcome outcome) {
        long id = outcome.member();
        Optional<Member> owner = owners.lockOwner(id);
        String key = id + ":" + outcome.id();
        if (owner.isEmpty() || records.existsById(key)) return;
        LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(outcome.playedAt()), ServiceTime.ZONE);
        LocalDateTime day = time.toLocalDate().atStartOfDay();
        int xp = 0;
        if (outcome.turns() > 0) {
            xp = switch (outcome.result()) {
                case "win" -> 20;
                case "draw" -> 10;
                default -> 5;
            };
            if (!records.completed(id, day, day.plusDays(1))) xp += 25;
        }
        RoofRecord record = new RoofRecord(key, owner.get(), time, outcome.result(), xp);
        record.match(outcome.turns(), outcome.practice(), outcome.opponent(), outcome.rival(),
                outcome.element(), outcome.against());
        records.save(record);
        if (ranks != null && !outcome.practice() && "win".equals(outcome.result())) {
            ranks.changed("week:" + day.with(DayOfWeek.MONDAY));
            ranks.changed("season:" + YearMonth.from(day));
        }
    }
}
