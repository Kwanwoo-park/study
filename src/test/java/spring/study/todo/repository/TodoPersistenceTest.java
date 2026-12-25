package spring.study.todo.repository;

import spring.study.common.time.ServiceTime;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.diary.entity.Diary;
import spring.study.diary.repository.DiaryRepository;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.organizer.CalendarService;
import spring.study.todo.entity.Todo;
import spring.study.todo.entity.TodoDueFilter;
import spring.study.todo.controller.TodoApiController;
import spring.study.todo.facade.TodoFacade;
import spring.study.todo.service.TodoSeriesService;
import spring.study.todo.service.TodoService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({TodoService.class, TodoSeriesService.class, DiaryService.class})
class TodoPersistenceTest {
    @Autowired private TodoRepository repository;
    @Autowired private TodoService service;
    @Autowired private TodoSeriesService series;
    @Autowired private MemberRepository members;
    @Autowired private DiaryRepository diaries;
    @Autowired private DiaryService diaryService;
    @Autowired private EntityManager entityManager;

    @Test
    void oneTaskSpansLeapDayAndMonthEndWithOneCompletionAndReview() throws Exception {
        var owner = members.saveAndFlush(member("period-owner@example.test", "01052525252"));
        var other = members.saveAndFlush(member("period-other@example.test", "01053535353"));
        var calendar = new CalendarService(entityManager);
        var feb = YearMonth.of(2028, 2);
        var auth = spy(JwtManager.class);
        when(auth.getLoginMember()).thenReturn(owner);
        var facade = new TodoFacade(service, series, null, null, null, null, null);
        var mvc = MockMvcBuilders.standaloneSetup(new TodoApiController(facade, auth, new CommonFacade()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/api/todo").contentType(MediaType.APPLICATION_JSON).content("""
                {"content":"자료 준비","startDate":"2028-02-28","dueDate":"2028-03-01"}
                """)).andExpect(status().isOk())
                .andExpect(jsonPath("$.todo.startDate").value("2028-02-28"))
                .andExpect(jsonPath("$.todo.dueDate").value("2028-03-01"));
        entityManager.flush();
        entityManager.clear();
        var tasks = service.findByMember(owner, false, 0, 10);
        assertThat(tasks.getTotalElements()).isOne();
        var id = tasks.getContent().get(0).id();
        var path = "/api/todo/" + id;
        assertThat(calendar.month(owner, feb)).extracting(CalendarService.Entry::day)
                .containsExactly(feb.atDay(28), feb.atDay(29));
        assertThat(calendar.month(owner, feb.plusMonths(1))).containsExactly(new CalendarService.Entry(
                LocalDate.of(2028, 3, 1), "할 일", "자료 준비", "/todo?task=" + id, feb.atDay(28), LocalDate.of(2028, 3, 1)));
        assertThat(calendar.month(other, feb)).isEmpty();
        mvc.perform(patch(path + "/completion").contentType(MediaType.APPLICATION_JSON).content("""
                {"completed":true}
                """)).andExpect(status().isOk());
        assertThat(calendar.month(owner, feb)).hasSize(2)
                .allMatch(entry -> entry.kind().equals("완료") && entry.link().equals("/todo?task=" + id));
        assertThat(calendar.month(owner, feb.plusMonths(1))).extracting(CalendarService.Entry::kind).containsExactly("완료");
        var today = ServiceTime.today();
        assertThat(service.findCompletedForWeek(owner, today, today.plusDays(1))).extracting(t -> t.id()).containsExactly(id);

        when(auth.getLoginMember()).thenReturn(other);
        mvc.perform(patch(path + "/due-date").contentType(MediaType.APPLICATION_JSON).content("""
                {"dueDate":"2028-03-03"}
                """)).andExpect(status().isNotFound());
        when(auth.getLoginMember()).thenReturn(owner);
        mvc.perform(patch(path + "/due-date").contentType(MediaType.APPLICATION_JSON).content("""
                {"startDate":"2028-01-31","dueDate":"2028-03-02"}
                """)).andExpect(status().isOk());
        assertThat(calendar.month(owner, feb)).hasSize(29);
        mvc.perform(patch(path + "/due-date").contentType(MediaType.APPLICATION_JSON).content("""
                {"dueDate":"2028-03-02"}
                """)).andExpect(status().isOk());
        assertThat(calendar.month(owner, feb)).isEmpty();
        assertThat(service.findById(id, owner).startDate()).isNull();
    }

    @Test
    void periodsRequireAnOrderedEndAndCannotBeRecurring() throws Exception {
        var owner = members.saveAndFlush(member("invalid-period@example.test", "01051515151"));
        var auth = spy(JwtManager.class);
        when(auth.getLoginMember()).thenReturn(owner);
        var facade = new TodoFacade(service, series, null, null, null, null, null);
        var mvc = MockMvcBuilders.standaloneSetup(new TodoApiController(facade, auth, new CommonFacade()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/api/todo").contentType(MediaType.APPLICATION_JSON).content("""
                {"content":"누락","startDate":"2028-03-01"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/todo").contentType(MediaType.APPLICATION_JSON).content("""
                {"content":"역순","startDate":"2028-03-01","dueDate":"2028-02-29"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/todo/series").contentType(MediaType.APPLICATION_JSON).content("""
                {"content":"반복","startDate":"2028-03-01","dueDate":"2028-03-02","frequency":"DAILY"}
                """)).andExpect(status().isBadRequest());
        assertThat(service.findByMember(owner, null, 0, 10)).isEmpty();
    }

    @Test
    void seriesEndpointsRequireBothOptionsAndOnlyTheOwnerCanStop() throws Exception {
        var owner = members.saveAndFlush(member("series-owner@example.test", "01077778888"));
        var other = members.saveAndFlush(member("series-other@example.test", "01088889999"));
        var auth = spy(JwtManager.class);
        var facade = new TodoFacade(service, series, null, null, null, null, null);
        var mvc = MockMvcBuilders.standaloneSetup(new TodoApiController(facade, auth, new CommonFacade()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var path = "/api/todo/series";
        var payload = """
                {"content":"독서 회고","dueDate":"2027-01-03","frequency":"WEEKLY"}
                """;
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(owner);
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk())
                .andExpect(jsonPath("$.todo.frequency").value("WEEKLY")).andExpect(jsonPath("$.todo.repeatActive").value(true));
        var first = service.findByMember(owner, null, 0, 10).getContent().get(0);
        mvc.perform(patch("/api/todo/" + first.id() + "/due-date").contentType(MediaType.APPLICATION_JSON).content("""
                {"startDate":"2027-01-01","dueDate":"2027-01-03"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("""
                {"content":"누락","dueDate":"2027-01-03"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("""
                {"content":"누락","frequency":"DAILY"}
                """)).andExpect(status().isBadRequest());
        when(auth.getLoginMember()).thenReturn(other);
        mvc.perform(delete(path + "/" + first.seriesId())).andExpect(status().isNotFound());
        when(auth.getLoginMember()).thenReturn(owner);
        mvc.perform(delete(path + "/" + first.seriesId())).andExpect(status().isOk());
        mvc.perform(get("/api/todo/" + first.id())).andExpect(status().isOk())
                .andExpect(jsonPath("$.todo.repeatActive").value(false));
        assertThat(service.findByMember(owner, null, 0, 10)).hasSize(1);
    }

    @Test
    void todosSurviveDiaryDeletionAndContentAndCompletionArePersisted() {
        Member member = members.save(member("owner@example.test", "01011112222"));
        Diary diary = diaries.save(Diary.builder().member(member).title("일기").content("본문").build());
        Long id = service.create("일기와 별개의 할 일", member).id();
        entityManager.flush();
        entityManager.clear();

        service.update(id, "수정한 내용", member);
        LocalDateTime completedAt = service.updateCompletion(id, true, member).completedAt();
        assertThat(completedAt).isNotNull();
        assertThat(service.updateCompletion(id, true, member).completedAt()).isEqualTo(completedAt);
        assertThat(service.updateCompletion(id, false, member).completedAt()).isNull();
        assertThat(service.updateCompletion(id, true, member).completedAt()).isAfterOrEqualTo(completedAt);
        diaries.deleteById(diary.getId());
        entityManager.flush();
        entityManager.clear();

        Todo saved = repository.findById(id).orElseThrow();
        assertThat(saved.getMember().getId()).isEqualTo(member.getId());
        assertThat(saved.getContent()).isEqualTo("수정한 내용");
        assertThat(saved.isCompleted()).isTrue();
        assertThat(saved.getCompletedAt()).isNotNull();
        assertThat(diaries.findById(diary.getId())).isEmpty();
    }

    @Test
    void eachSectionSortsAndPagesByItsOwnTimestampWithoutIncludingAnotherMember() {
        Member owner = members.saveAndFlush(member("sort-owner@example.test", "01022223333"));
        Member other = members.saveAndFlush(member("sort-other@example.test", "01033334444"));
        LocalDateTime time = LocalDateTime.of(2026, 11, 17, 12, 0);
        Todo pendingNew = create(owner, "최근 생성", time, null);
        Todo pendingOld = create(owner, "이전 생성", time.minusDays(1), null);
        Todo completedNew = create(owner, "최근 완료", time.minusDays(3), time);
        Todo completedOld = create(owner, "이전 완료", time.minusDays(2), time.minusHours(1));
        create(other, "다른 회원", time.plusDays(1), time.plusDays(1));
        service.update(completedOld.getId(), "완료 후 내용 수정", owner);
        entityManager.flush();
        entityManager.clear();

        assertThat(service.findByMember(owner, false, 0, 20).getContent())
                .extracting(todo -> todo.id()).containsExactly(pendingNew.getId(), pendingOld.getId());
        assertThat(service.findByMember(owner, true, 0, 1).getContent())
                .extracting(todo -> todo.id()).containsExactly(completedNew.getId());
        assertThat(service.findByMember(owner, true, 1, 1).getContent())
                .extracting(todo -> todo.id()).containsExactly(completedOld.getId());
        assertThat(service.findById(completedOld.getId(), owner).completedAt()).isEqualTo(time.minusHours(1));
    }

    @Test
    void dueFiltersAndWeeklyReviewShowOnlyTheOwnersMatchingRecords() {
        Member owner = members.saveAndFlush(member("week-owner@example.test", "01022223333"));
        Member other = members.saveAndFlush(member("week-other@example.test", "01033334444"));
        LocalDate today = ServiceTime.today();
        Long dueToday = service.create("오늘 할 일", today, owner).id();
        Long overdue = service.create("지난 일", today.minusDays(1), owner).id();
        Long future = service.create("다음 일", today.plusDays(1), owner).id();
        service.create("다른 사람의 오늘", today, other);
        Long completed = service.create("완료", today, owner).id();
        service.updateCompletion(completed, true, owner);
        Diary diary = diaries.saveAndFlush(Diary.builder().member(owner).title("이번 주 기록").content("본문").build());
        diaries.saveAndFlush(Diary.builder().member(other).title("다른 기록").content("본문").build());
        entityManager.flush();
        entityManager.clear();

        assertThat(service.findByDueDate(owner, TodoDueFilter.TODAY, 0, 20).getContent())
                .extracting(item -> item.id()).containsExactly(dueToday);
        assertThat(service.findByDueDate(owner, TodoDueFilter.OVERDUE, 0, 20).getContent())
                .extracting(item -> item.id()).containsExactly(overdue);
        assertThat(service.findByDueDate(owner, TodoDueFilter.UPCOMING, 0, 20).getContent())
                .extracting(item -> item.id()).containsExactly(future);
        assertThat(service.findCompletedForWeek(owner, today, today.plusDays(1)).getContent())
                .extracting(item -> item.id()).containsExactly(completed);
        assertThat(diaryService.findForWeek(owner, today, today.plusDays(1)).getContent())
                .extracting(item -> item.getId()).containsExactly(diary.getId());
        assertThat(service.updateDueDate(dueToday, null, owner).dueDate()).isNull();
    }

    @Test
    void dueFiltersIncludeBothEndsOfAPeriodAndExcludeOtherMembersAndCompletedTasks() {
        var owner = members.saveAndFlush(member("dates-owner@example.test", "01054545454"));
        var other = members.saveAndFlush(member("dates-other@example.test", "01055555555"));
        var today = ServiceTime.today();
        var yesterday = today.minusDays(1);
        var tomorrow = today.plusDays(1);
        service.create("종료", yesterday, today, owner, null);
        service.create("진행 중", yesterday, tomorrow, owner, null);
        service.create("시작", today, tomorrow, owner, null);
        service.create("예정", tomorrow, tomorrow.plusDays(1), owner, null);
        service.create("지남", yesterday.minusDays(1), yesterday, owner, null);
        service.create("다른 회원", today, tomorrow, other, null);
        service.updateCompletion(service.create("완료", today, tomorrow, owner, null).id(), true, owner);
        assertThat(service.findByDueDate(owner, TodoDueFilter.TODAY, 0, 20))
                .extracting(item -> item.content()).containsExactly("종료", "진행 중", "시작");
        assertThat(service.findByDueDate(owner, TodoDueFilter.UPCOMING, 0, 20))
                .extracting(item -> item.content()).containsExactly("예정");
        assertThat(service.findByDueDate(owner, TodoDueFilter.OVERDUE, 0, 20))
                .extracting(item -> item.content()).containsExactly("지남");
    }

    @Test
    void personalSearchHandlesKeyboardLayoutWithoutIncludingOtherMembers() {
        Member owner = members.saveAndFlush(member("search-owner@example.test", "01022223335"));
        Member other = members.saveAndFlush(member("search-other@example.test", "01033334446"));
        Long task = service.create("test plan", ServiceTime.today(), owner).id();
        service.create("test plan", ServiceTime.today(), other);
        assertThat(service.searchOwn(owner, "ㅅㄷㄴㅅ")).extracting(item -> item.id()).containsExactly(task);
    }

    private Todo create(Member member, String content, LocalDateTime createdAt, LocalDateTime completedAt) {
        Todo todo = repository.saveAndFlush(Todo.builder().member(member).content(content).completed(completedAt != null).build());
        entityManager.createQuery("update todo t set t.registerTime = :createdAt, t.completedAt = :completedAt where t.id = :id")
                .setParameter("createdAt", createdAt).setParameter("completedAt", completedAt).setParameter("id", todo.getId()).executeUpdate();
        entityManager.clear();
        return todo;
    }

    private Member member(String email, String phone) {
        return Member.builder().email(email).pwd("test-password").name("회원").role(Role.USER)
                .phone(phone).birth("20000101").profile("profile.png").build();
    }
}
