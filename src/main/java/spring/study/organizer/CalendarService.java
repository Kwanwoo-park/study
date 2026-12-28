package spring.study.organizer;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.entity.ChatPoll;
import spring.study.diary.entity.Diary;
import spring.study.member.entity.Member;
import spring.study.todo.entity.Todo;
import spring.study.todo.entity.TodoSeries;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CalendarService {
    private final EntityManager em;

    public record Entry(LocalDate day, String kind, String title, String link,
                        @JsonInclude(JsonInclude.Include.NON_NULL) LocalDate startDate,
                        @JsonInclude(JsonInclude.Include.NON_NULL) LocalDate endDate) {
        public Entry(LocalDate day, String kind, String title, String link) {
            this(day, kind, title, link, null, null);
        }
    }

    @Transactional(readOnly = true)
    public List<Entry> month(Member owner, YearMonth month) {
        LocalDate start = month.atDay(1);
        LocalDate end = start.plusMonths(1);
        ArrayList<Entry> entries = new ArrayList<>();
        for (Todo todo : em.createQuery("""
                select t from todo t where t.member=:member and t.dueDate>=:start
                    and coalesce(t.startDate,t.dueDate)<:end
                """, Todo.class).setParameter("member", owner).setParameter("start", start).setParameter("end", end).getResultList()) {
            String kind = todo.isCompleted() ? "완료" : "할 일";
            String link = "/todo?task=" + todo.getId();
            if (todo.getStartDate() == null) {
                entries.add(new Entry(todo.getDueDate(), kind, todo.getContent(), link));
                continue;
            }
            // Only expand the visible month. All days lead to the same task and completion state.
            LocalDate first = todo.getStartDate().isBefore(start) ? start : todo.getStartDate();
            for (LocalDate day = first; day.isBefore(end) && !day.isAfter(todo.getDueDate()); day = day.plusDays(1)) {
                entries.add(new Entry(day, kind, todo.getContent(), link, todo.getStartDate(), todo.getDueDate()));
            }
        }
        for (TodoSeries series : em.createQuery("select s from TodoSeries s where s.member=:member and s.nextDue<:end", TodoSeries.class)
                .setParameter("member", owner).setParameter("end", end).getResultList()) {
            LocalDate day = series.getNextDue();
            if (day.isBefore(start)) day = series.getFrequency().next(day, start);
            while (day != null && day.isBefore(end)) {
                entries.add(new Entry(day, "반복 예정", series.getContent(), null));
                day = series.getFrequency().next(day, day);
            }
        }
        for (Diary diary : em.createQuery("""
                select d from diary d where d.member=:member and d.registerTime>=:start and d.registerTime<:end
                """, Diary.class).setParameter("member", owner).setParameter("start", start.atStartOfDay())
                .setParameter("end", end.atStartOfDay()).getResultList()) {
            entries.add(new Entry(diary.getRegisterTime().toLocalDate(), "일기", diary.getTitle(), "/diary/write?id="+diary.getId()));
        }
        for (ChatPoll poll : em.createQuery("""
                select p from ChatPoll p join fetch p.room where p.meetingAt>=:start and p.meetingAt<:end
                and exists (select c.room.id from ChatRoomMember c where c.room=p.room and c.member=:member)
                """, ChatPoll.class).setParameter("member", owner).setParameter("start", start.atStartOfDay())
                .setParameter("end", end.atStartOfDay()).getResultList()) {
            LocalDateTime time = poll.getMeetingAt();
            entries.add(new Entry(time.toLocalDate(), "약속", time.toLocalTime() + " " + poll.getTitle() +
                    " · " + poll.getOptions().get(poll.getChosenOption()), "/studio?room=" + poll.getRoom().getRoomId()+"&meeting="+poll.getId()+"#rooms"));
        }
        for (Object[] post : em.createQuery("""
                select b.registerTime,b.content,b.id from board b
                where b.member=:member and b.registerTime>=:start and b.registerTime<:end
                """,Object[].class).setParameter("member",owner).setParameter("start",start.atStartOfDay())
                .setParameter("end",end.atStartOfDay()).getResultList()) {
            entries.add(new Entry(((java.time.LocalDateTime)post[0]).toLocalDate(),"게시글",
                    (String)post[1],"/board/view?id="+post[2]));
        }
        List<Object[]> tasks = em.createQuery("""
                select t.due,t.body,t.done,t.room.roomId,t.id from RoomTask t where t.assignee=:member and t.due>=:start and t.due<:end
                and exists(select c.room.id from ChatRoomMember c where c.room=t.room and c.member=:member)
                """,Object[].class).setParameter("member",owner).setParameter("start",start).setParameter("end",end).getResultList();
        for (Object[] t : tasks) {
            entries.add(new Entry((LocalDate)t[0], (boolean)t[2] ? "그룹 완료" : "그룹 할 일",(String)t[1],"/studio?room="+t[3]+"&task="+t[4]+"#rooms"));
        }
        entries.sort(Comparator.comparing(Entry::day).thenComparing(Entry::kind).thenComparing(Entry::title));
        return entries;
    }
}
