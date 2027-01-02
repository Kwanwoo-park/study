package spring.study.studio.activity;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.common.time.ServiceTime;
import spring.study.common.web.RequestChecks;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Component
@RequiredArgsConstructor
public class ActivityHistory {
    private final EntityManager em;

    public record Streak(int current, int longest) {}
    public record Day(LocalDate date, int count, Integer checks, Integer tasks, Integer posts, Integer focus) {}
    public record History(LocalDate start, LocalDate today, int activeDays, int total, Streak streak, List<Day> days) {}

    // Yesterday's streak remains active while today's check-in is still possible.
    static Streak streak(Collection<LocalDate> days, LocalDate today) {
        LocalDate previous = null;
        int run = 0, longest = 0;
        for (LocalDate day : new TreeSet<>(days)) {
            run = day.minusDays(1).equals(previous) ? run + 1 : 1;
            longest = Math.max(longest, run);
            previous = day;
        }
        return new Streak(previous == null || previous.isBefore(today.minusDays(1)) ? 0 : run, longest);
    }

    public History read(Member owner, boolean personal) {
        return read(owner,personal,personal,personal,"all");
    }

    public History read(Member owner, boolean personal, boolean includePrivate, boolean includeRoom, String filter) {
        validateFilter(filter);
        boolean all = filter.equals("all");
        LocalDateTime now = ServiceTime.now();
        LocalDate today = now.toLocalDate();
        LocalDate start = today.minusDays(364);
        TreeMap<LocalDate, int[]> counts = new TreeMap<>();
        if (all || filter.equals("checks")) {
            List<Object[]> checks = em.createQuery("""
                    select c.checkedOn, count(c) from ChallengeCheck c
                    where c.participant.member=:owner and c.checkedOn between :start and :end
                    and (c.participant.challenge.linkOpen=true
                         or (:rooms=true and c.participant.challenge.room is not null)
                         or (:privateOnly=true and c.participant.challenge.room is null))
                    group by c.checkedOn
                    """, Object[].class).setParameter("rooms",includeRoom).setParameter("privateOnly",includePrivate)
                    .setParameter("owner", owner).setParameter("start", start)
                    .setParameter("end", today).getResultList();
            add(counts, checks, 0);
        }
        // Public profiles only expose explicitly enabled check-in counts, never private work or diary entries.
        if (personal && (all || filter.equals("tasks"))) {
            aggregate(counts, owner, start, now, 1, "t.completedAt", "todo t where t.member=:owner and t.completed=true");
            aggregate(counts, owner, start, now, 1, "t.completedAt", """
                    RoomTask t where t.assignee=:owner and t.done=true and exists
                    (select c.member.id from ChatRoomMember c where c.member=:owner and c.room=t.room)
                    """);
        }
        if (personal && (all || filter.equals("posts"))) {
            aggregate(counts, owner, start, now, 2, "t.registerTime", "board t where t.member=:owner");
        }
        if (personal && (all || filter.equals("focus"))) {
            aggregate(counts, owner, start, now, 3, "t.endsAt", "FocusSession t where t.owner=:owner");
        }
        ArrayList<Day> days = new ArrayList<>();
        int total = 0;
        for (Map.Entry<LocalDate, int[]> entry : counts.entrySet()) {
            int[] c = entry.getValue();
            int value = Arrays.stream(c).sum();
            if (value == 0) continue;
            total += value;
            days.add(new Day(entry.getKey(), value, c[0], personal ? c[1] : null, personal ? c[2] : null, personal ? c[3] : null));
        }
        return new History(start, today, days.size(), total, streak(counts.keySet(), today), days);
    }

    public record Event(String type, String title, String url) {}

    private static void validateFilter(String filter) {
        RequestChecks.require(Set.of("checks", "tasks", "posts", "focus", "all").contains(filter),
                "활동 종류를 확인해 주세요.");
    }

    public List<Event> details(Member me, LocalDate date, String filter) {
        validateFilter(filter);
        LocalDate today = ServiceTime.today();
        RequestChecks.require(!date.isAfter(today) && date.isAfter(today.minusDays(365)), "날짜를 확인해 주세요.");
        ArrayList<Event> result = new ArrayList<>();
        if (filter.equals("all") || filter.equals("checks")) {
            for (String row : em.createQuery("""
                    select x.participant.challenge.title from ChallengeCheck x
                    where x.participant.member=:me and x.checkedOn=:date
                    """,String.class).setParameter("me",me).setParameter("date",date).getResultList())
                result.add(new Event("인증",row,null));
        }
        if (filter.equals("all") || filter.equals("tasks")) {
            events(result,me,date,"할 일","/todo?task=","select t.id,t.content from todo t where t.member=:me and t.completed=true and t.completedAt");
            events(result,me,date,"그룹 할 일",null,"""
                    select t.id,t.body from RoomTask t where t.assignee=:me and t.done=true
                    and exists (select m.member.id from ChatRoomMember m where m.member=:me and m.room=t.room) and t.completedAt""");
        }
        if (filter.equals("all") || filter.equals("posts"))
            events(result,me,date,"게시글","/board/view?id=","select t.id,t.content from board t where t.member=:me and t.registerTime");
        if (filter.equals("all") || filter.equals("focus"))
            events(result,me,date,"집중",null,"select t.id,t.minutes from FocusSession t where t.owner=:me and t.endsAt");
        return result;
    }

    private void events(List<Event> result, Member me, LocalDate day, String type, String link, String query) {
        LocalDateTime end = day.equals(ServiceTime.today()) ? ServiceTime.now() : day.atTime(java.time.LocalTime.MAX);
        for (Object[] row : em.createQuery(query+" between :start and :end",Object[].class).setParameter("me",me)
                .setParameter("start",day.atStartOfDay()).setParameter("end",end).getResultList()) {
            String title = Objects.toString(row[1],"");
            if ("집중".equals(type)) title += "분";
            result.add(new Event(type,title.length() > 100 ? title.substring(0,100)+"…" : title, link == null ? null : link+row[0]));
        }
    }

    private void aggregate(Map<LocalDate, int[]> counts, Member member, LocalDate start, LocalDateTime now,
                           int column, String field, String source) {
        String date = "cast(" + field + " as LocalDate)";
        List<Object[]> rows = em.createQuery("select " + date + ", count(t) from " + source +
                        " and " + field + " between :start and :now group by " + date, Object[].class)
                .setParameter("owner", member).setParameter("start", start.atStartOfDay())
                .setParameter("now", now).getResultList();
        add(counts, rows, column);
    }

    private void add(Map<LocalDate, int[]> counts, List<Object[]> rows, int column) {
        for (Object[] row : rows) counts.computeIfAbsent((LocalDate)row[0], ignored -> new int[4])[column] += ((Number)row[1]).intValue();
    }
}
