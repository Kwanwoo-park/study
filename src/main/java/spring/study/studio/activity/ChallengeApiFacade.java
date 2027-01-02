package spring.study.studio.activity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.entity.Board;
import spring.study.common.cache.Rankings;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.studio.social.RoomAccess;

import java.time.LocalDate;
import java.util.*;

import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@Service
@Transactional
@RequiredArgsConstructor
public class ChallengeApiFacade {
    private final EntityManager em;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private spring.study.common.cache.Rankings ranks;
    private final RoomAccess rooms;
    private final VisibilityAccessPolicy visibility;

    public record Create(String title, String goal, LocalDate start, int days, String room, boolean linkOpen, String weekdays) {
        public Create(String title, String goal, LocalDate start, int days, String room, boolean linkOpen) {
            this(title, goal, start, days, room, linkOpen, "1234567");
        }
    }
    public record Check(boolean done, String note, Long boardId) {}
    public record Summary(String code, String title, String goal, String scope, LocalDate starts, LocalDate ends,
                          boolean joined, boolean owner, boolean ended, boolean today, boolean canCheck, int days, boolean canClose, String weekdays) {}
    public record Progress(String name, int count, int streak, boolean today, String note, Long boardId) {}
    public record Entry(LocalDate day, String note, Long boardId) {}
    private record Totals(long id, long count, int streak) {}
    private record CheckDetail(Long participantId, LocalDate checkedOn, String note, Long boardId) {}
    public record Detail(Summary challenge, String room, LocalDate today, List<Entry> history,
                         ActivityHistory.Streak streak, List<Progress> people, long peopleCount, String remindTime,
                         List<Leader> leaders) {}
    public record Leader(String name, long count) {}
    public record Reminder(String time) {}

    static String schedule(DailyChallenge c) {
        return c.weekdays == null ? "1234567" : c.weekdays;
    }

    static boolean scheduled(DailyChallenge c, LocalDate day) {
        return schedule(c).contains(Integer.toString(day.getDayOfWeek().getValue()));
    }

    private LocalDate previousDay(DailyChallenge c, LocalDate day) {
        LocalDate previous = day.minusDays(1);
        while (previous.isAfter(c.ends) || !scheduled(c,previous)) {
            previous = previous.isAfter(c.ends) ? c.ends : previous.minusDays(1);
        }
        return previous;
    }

    private boolean canClose(DailyChallenge c, Member me) {
        return c.owner.getId().equals(me.getId()) || c.room != null && c.room.canManage(me);
    }

    private LocalDate endDate(DailyChallenge c) {
        return c.closedOn != null && c.closedOn.isBefore(c.ends) ? c.closedOn : c.ends;
    }

    private ActivityHistory.Streak streak(DailyChallenge c, Collection<LocalDate> days, LocalDate today) {
        HashSet<LocalDate> completed = new HashSet<>(days);
        LocalDate end = endDate(c);
        int run = 0, longest = 0;
        for (LocalDate d = c.starts; !d.isAfter(end) && !d.isAfter(today); d = d.plusDays(1)) {
            if (!scheduled(c,d)) continue;
            if (completed.contains(d)) longest = Math.max(longest, ++run);
            else if (c.closed || !today.equals(d)) run = 0;
        }
        return new ActivityHistory.Streak(run,longest);
    }

    private Summary summary(DailyChallenge c, Member me, boolean joined, boolean checked, LocalDate today) {
        boolean ended = c.closed || today.isAfter(c.ends);
        LocalDate end = endDate(c);
        return new Summary(c.code, c.title, c.goal, c.room != null ? "ROOM" : c.linkOpen ? "LINK" : "PRIVATE",
                c.starts, end, joined, c.owner.getId().equals(me.getId()), ended, checked,
                joined && !ended && !today.isBefore(c.starts) && scheduled(c, today),
                end.isBefore(c.starts) ? 0 : (int)c.starts.datesUntil(end.plusDays(1)).filter(day -> scheduled(c, day)).count(),
                canClose(c, me), schedule(c));
    }

    @Transactional(readOnly = true)
    public List<Summary> list(Member me) {
        LocalDate today = ServiceTime.today();
        List<Object[]> rows = em.createQuery("""
                select c, p.active, x.id from DailyChallenge c
                left join ChallengeParticipant p on p.challenge=c and p.member=:me
                left join ChallengeCheck x on x.participant=p and x.checkedOn=:today
                where (c.room is null and (c.owner=:me or p.active=true))
                or (c.room is not null and exists (select m.member.id from ChatRoomMember m
                    where m.member=:me and m.room=c.room) and (p.active=true or (c.closed=false and c.ends>=:today)))
                order by c.closed, c.ends desc, c.id desc
                """, Object[].class).setParameter("me", me).setParameter("today", today).getResultList();
        return rows.stream().map(r -> summary((DailyChallenge)r[0], me, Boolean.TRUE.equals(r[1]), r[2]!=null, today)).toList();
    }

    public String create(Member me, Create input) {
        LocalDate today = ServiceTime.today();
        require(input.days >= 1 && input.days <= 365, "기간은 1~365일로 정해 주세요.");
        require(input.room == null || !input.linkOpen, "채팅방 챌린지는 초대 링크로 공개할 수 없어요.");
        DailyChallenge c = new DailyChallenge();
        c.starts = Objects.requireNonNullElse(input.start, today);
        require(!c.starts.isBefore(today) && !c.starts.isAfter(today.plusYears(1)), "시작일은 오늘부터 1년 이내로 선택해 주세요.");
        c.ends = c.starts.plusDays(input.days - 1);
        c.weekdays = Objects.requireNonNullElse(input.weekdays, "1234567");
        require(c.weekdays.matches("[1-7]{1,7}") && c.weekdays.chars().distinct().count()==c.weekdays.length()
                && c.starts.datesUntil(c.ends.plusDays(1)).anyMatch(d -> scheduled(c,d)), "기간 안에 인증 요일을 선택해 주세요.");
        c.title = text(input.title, 80);
        c.goal = text(input.goal, 240);
        c.owner = me;
        c.code = UUID.randomUUID().toString();
        c.linkOpen = input.linkOpen;
        if (input.room != null) c.room = rooms.lock(me, input.room);
        em.persist(c);
        enroll(me, c);
        return c.code;
    }

    private DailyChallenge access(Member me, UUID key, boolean write) {
        TypedQuery<DailyChallenge> query = em.createQuery("from DailyChallenge c where c.code=:code", DailyChallenge.class)
                .setParameter("code", key.toString());
        if (write) query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        DailyChallenge c = found(query.getSingleResultOrNull());
        if (c.room == null) allowed(c.linkOpen || c.owner.getId().equals(me.getId()));
        else if (write) rooms.lock(me, c.room.getRoomId());
        else rooms.room(me, c.room.getRoomId());
        return c;
    }

    private ChallengeParticipant participant(Member me, DailyChallenge c) {
        return em.createQuery("from ChallengeParticipant p where p.member=:me and p.challenge=:c", ChallengeParticipant.class)
                .setParameter("me", me).setParameter("c", c).getSingleResultOrNull();
    }

    private void enroll(Member me, DailyChallenge c) {
        if (ranks != null) ranks.changed("challenge:" + c.id);
        ChallengeParticipant p = new ChallengeParticipant();
        p.member = me;
        p.challenge = c;
        p.joined = ServiceTime.today();
        p.active = true;
        em.persist(p);
    }

    public void participate(Member me, UUID key, boolean join) {
        DailyChallenge c = access(me, key, true);
        if (ranks != null) ranks.changed("challenge:" + c.id);
        allowed(join || !c.owner.getId().equals(me.getId()));
        require(!join || !c.closed && !ServiceTime.today().isAfter(c.ends), "종료된 챌린지예요.");
        ChallengeParticipant p = participant(me, c);
        if (p != null) { p.active = join; if (!join) p.remindTime = null; }
        else if (join) enroll(me, c);
    }

    public void close(Member me, UUID key) {
        DailyChallenge c = access(me, key, true);
        allowed(canClose(c, me));
        if (!c.closed) {
            c.closedOn = ServiceTime.today();
            c.closed = true;
        }
    }

    @Transactional(readOnly = true)
    public boolean shared(Member me, UUID key) {
        DailyChallenge c = access(me, key, false);
        return c.linkOpen || c.room != null;
    }

    public void check(Member me, UUID key, Check input) {
        DailyChallenge c = access(me, key, true);
        if (ranks != null) ranks.changed("challenge:" + c.id);
        LocalDate today = ServiceTime.today();
        ChallengeParticipant p = participant(me, c);
        allowed(p != null && p.active);
        require(!c.closed && scheduled(c,today) && !today.isBefore(c.starts) && !today.isAfter(c.ends), "인증 가능한 기간이 아니에요.");
        ChallengeCheck x = em.createQuery("from ChallengeCheck x where x.participant=:p and x.checkedOn=:day", ChallengeCheck.class)
                .setParameter("p", p).setParameter("day", today).getSingleResultOrNull();
        if (!input.done) {
            if (x != null) em.remove(x);
            return;
        }
        if (input.boardId != null) {
            Board post = found(em.find(Board.class, input.boardId));
            allowed(post.getMember().getId().equals(me.getId()) && visibility.canViewBoard(post, me));
        }
        if (x == null) {
            x = new ChallengeCheck();
            x.participant = p;
            x.checkedOn = today;
            Integer previous = em.createQuery("""
                    select x.runLength from ChallengeCheck x where x.participant=:p and x.checkedOn=:previous
                    """, Integer.class).setParameter("p",p).setParameter("previous",previousDay(c,today)).getSingleResultOrNull();
            x.runLength = previous == null ? 1 : previous + 1;
        }
        x.note = input.note == null || input.note.isBlank() ? "" : text(input.note, 160);
        x.boardId = input.boardId;
        if (x.id == null) em.persist(x);
    }

    @Transactional(readOnly = true)
    public Detail detail(Member me, UUID key) { return detail(me,key,0); }

    public String rotate(Member me, UUID key) {
        DailyChallenge c = access(me,key,true);
        allowed(c.linkOpen && c.owner.getId().equals(me.getId()));
        require(!c.closed && !c.ends.isBefore(ServiceTime.today()), "종료된 챌린지예요.");
        c.code = UUID.randomUUID().toString();
        StudioProfile profile = em.createQuery("from StudioProfile p where p.owner=:me",StudioProfile.class)
                .setParameter("me",me).setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull();
        if (profile != null) {
            if (key.toString().equals(profile.challengeKey)) profile.challengeKey=c.code;
            if (profile.extraPins != null) profile.extraPins=profile.extraPins.replace(key.toString(),c.code);
        }
        return c.code;
    }

    public void reminder(Member me, UUID key, Reminder input) {
        DailyChallenge c = access(me,key,true);
        ChallengeParticipant p = found(participant(me,c));
        allowed(p.active && !c.closed);
        require(input.time == null || input.time.matches("([01][0-9]|2[0-3]):[0-5][0-9]"), "알림 시간을 확인해 주세요.");
        p.remindTime = input.time;
    }

    private static final String ACTIVE = """
            where p.challenge=:c and p.active=true
            and (p.challenge.room is null or exists (select m.member.id from ChatRoomMember m
                 where m.room=p.challenge.room and m.member=p.member))
            """;

    @Transactional(readOnly = true)
    public Detail detail(Member me, UUID key, int page) {
        require(page >= 0 && page < 10000, "페이지를 확인해 주세요.");
        DailyChallenge c = access(me, key, false);
        LocalDate today = ServiceTime.today();
        ChallengeParticipant mine = participant(me, c);
        boolean joined = mine != null && mine.active;
        ArrayList<Entry> history = new ArrayList<>();
        ArrayList<Progress> people = new ArrayList<>();
        long count = 0;
        if (joined) {
            count = em.createQuery("select count(p) from ChallengeParticipant p " + ACTIVE,Long.class).setParameter("c",c).getSingleResult();
            List<ChallengeParticipant> participants = em.createQuery(
                    "select p from ChallengeParticipant p join fetch p.member " + ACTIVE
                            + " order by p.id", ChallengeParticipant.class).setParameter("c", c)
                    .setFirstResult(page*20).setMaxResults(20).getResultList();
            // After closing, a missed final scheduled day breaks the streak, including an early close today.
            LocalDate end = endDate(c);
            boolean finished = c.closed || today.isAfter(end);
            LocalDate last = previousDay(c, finished ? end.plusDays(1) : today);
            HashMap<Long, Totals> totals = new HashMap<>();
            if (!participants.isEmpty()) {
                em.createQuery("""
                        select x.participant.id, count(x), max(case when x.checkedOn=:today or x.checkedOn=:previous
                             then x.runLength else 0 end)
                        from ChallengeCheck x where x.participant in :participants group by x.participant.id
                        """,Totals.class).setParameter("participants",participants).setParameter("today",finished ? last : today)
                        .setParameter("previous",last).getResultList().forEach(t -> totals.put(t.id,t));
            }
            HashMap<Long, CheckDetail> latest = new HashMap<>();
            for (CheckDetail x : em.createQuery("""
                    select x.participant.id, x.checkedOn, x.note, x.boardId from ChallengeCheck x
                    where x.participant=:me or (x.checkedOn=:today and x.participant in :participants)
                    order by x.checkedOn desc
                    """, CheckDetail.class).setParameter("participants", participants).setParameter("me", mine)
                    .setParameter("today", today).getResultList()) {
                if (x.participantId.equals(mine.id)) history.add(new Entry(x.checkedOn, x.note, x.boardId));
                if (x.checkedOn.equals(today)) latest.put(x.participantId, x);
            }
            for (ChallengeParticipant p : participants) {
                Totals score = totals.getOrDefault(p.id,new Totals(p.id,0,0));
                CheckDetail x = latest.get(p.id);
                Long board = x == null ? null : x.boardId;
                if (board != null && !visibility.canViewBoard(em.find(Board.class, board), me)) board = null;
                people.add(new Progress(p.member.getName(), (int)score.count, score.streak,
                        x != null, x == null ? null : x.note, board));
            }
        }
        List<LocalDate> dates = history.stream().map(Entry::day).toList();
        return new Detail(summary(c, me, joined, dates.contains(today), today),
                c.room == null ? null : c.room.getRoomId(), today, history, streak(c, dates, today), people, count,
                joined ? mine.remindTime : null, joined && page == 0 ? leaders(c) : List.of());
    }

    private List<Leader> leaders(DailyChallenge c) {
        java.util.function.Supplier<List<spring.study.common.cache.Rankings.Score>> query = () -> em.createQuery(
                "select p.id,count(x) from ChallengeParticipant p join ChallengeCheck x on x.participant=p "
                        + ACTIVE + " group by p.id order by count(x) desc,p.id",Object[].class)
                .setParameter("c",c).setMaxResults(10).getResultList().stream()
                .map(row -> new spring.study.common.cache.Rankings.Score((Long)row[0],(Long)row[1])).toList();
        List<Rankings.Score> scores = ranks == null ? query.get() : ranks.top("challenge:" + c.id,20,query);
        if (scores.isEmpty()) return List.of();
        HashMap<Long, String> names = new HashMap<>();
        em.createQuery("select p.id,p.member.name from ChallengeParticipant p " + ACTIVE + " and p.id in :ids",Object[].class)
                .setParameter("c",c).setParameter("ids",scores.stream().map(r -> r.id()).toList())
                .getResultList().forEach(row -> names.put((Long)row[0],(String)row[1]));
        return scores.stream().filter(r -> names.containsKey(r.id())).limit(5)
                .map(r -> new Leader(names.get(r.id()),r.points())).toList();
    }
}
