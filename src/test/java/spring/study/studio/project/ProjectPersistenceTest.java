package spring.study.studio.project;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import spring.study.H2JpaTest;
import spring.study.board.entity.Board;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.trace.TraceFlow;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.memo.entity.Memo;
import spring.study.memo.entity.MemoColor;
import spring.study.notification.entity.Notification;
import spring.study.notification.service.NotificationService;
import spring.study.organizer.CalendarService;
import spring.study.studio.Marks;
import spring.study.studio.activity.ActivityHistory;
import spring.study.studio.activity.ChallengeApiFacade;
import spring.study.studio.activity.ProfileApiFacade;
import spring.study.common.time.ServiceTime;
import spring.study.studio.social.RoomAccess;
import spring.study.studio.social.RoomCollaboration;
import spring.study.studio.social.TaskEdit;
import spring.study.todo.entity.Todo;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@H2JpaTest
@Import({TraceFlow.class, Marks.class, RoomAccess.class, RoomCollaboration.class,
        TemplateLibrary.class, ProjectApiFacade.class, ProjectDraftService.class, CalendarService.class, ActivityHistory.class,
        ChallengeApiFacade.class, spring.study.studio.activity.ChallengeReminders.class, ProfileApiFacade.class})
class ProjectPersistenceTest {
    @Autowired EntityManager em;
    @Autowired ChallengeApiFacade challenges;
    @Autowired ProfileApiFacade profiles;
    @Autowired CalendarService calendar;
    @MockitoBean NotificationService alerts;
    @MockitoBean VisibilityAccessPolicy visibility;
    private Member me, other;

    @BeforeEach void members() {
        when(alerts.createUngrouped(any(), anyString(), any(), anyString())).thenAnswer(x -> new Notification());
        me = user("owner", 1);
        other = user("other", 2);
    }

    private Member user(String name, int number) {
        Member m = Member.builder().email(name+"@example.test").name(name).pwd("test-hash")
                .phone("0100000000"+number).birth("2000-01-01").profile("profile.png").role(Role.USER).build();
        em.persist(m);
        return m;
    }

    @Autowired TemplateLibrary templates;
    @Autowired ProjectApiFacade projects;
    @Autowired RoomCollaboration tasks;

    @Test void cloneResetsChecksKeepsCodeAndDatesAndSurvivesRevocation() {
        long id = templates.save(me, null,
                new TemplateLibrary.Document("일주일", "# 계획\n- [x] 시작 @+0\n- [ ] 정리 @+6\n```\n- [ ] 예시\n```", 0));
        assertThat(templates.list(me).get(0).shareKey()).isNull();
        assertThat(templates.list(other)).isEmpty();
        templates.share(me, id, new TemplateLibrary.Share(true, 0));
        TemplateLibrary.Summary shared = templates.list(me).get(0);
        UUID key = UUID.fromString(shared.shareKey());
        ProjectApiFacade.Create create = new ProjectApiFacade.Create(UUID.randomUUID(),
                null, null, null, null, key, LocalDate.of(2027,1,1));
        long project = projects.create(other, create);
        assertThat(projects.create(other, create)).isEqualTo(project);
        em.flush();
        em.clear();
        assertThat(templates.list(me).get(0).copies()).isOne();
        ProjectApiFacade.Details view = projects.detail(other, project);
        assertThat(view.body()).isEqualTo("# 계획\n```\n- [ ] 예시\n```");
        assertThat(view.cards()).extracting(ProjectApiFacade.Card::state).containsExactly("OPEN","OPEN");
        assertThat(view.cards()).extracting(ProjectApiFacade.Card::due).containsExactly(LocalDate.of(2027,1,1), LocalDate.of(2027,1,7));
        assertThat(calendar.month(other, YearMonth.of(2027, 1))).hasSize(2);
        ProjectApiFacade.Card card = view.cards().get(0);
        projects.move(other, project, card.id(), new ProjectApiFacade.Move("DOING","OPEN",card.revision()));
        em.flush();
        ProjectApiFacade.Card doing = projects.detail(other, project).cards().get(0);
        assertThat(doing.state()).isEqualTo("DOING");
        projects.move(other, project, card.id(), new ProjectApiFacade.Move("DONE","DOING",doing.revision()));
        templates.save(me, id, new TemplateLibrary.Document("수정","개인 내용",shared.revision()));
        assertThat(templates.list(me).get(0).shareKey()).isNull();
        assertThat(projects.list(me)).isEmpty();
        assertThat(projects.list(other)).hasSize(1);
        projects.delete(other, project);
        em.flush();
        em.clear();
        assertThat(em.find(Todo.class, card.taskId()).isCompleted()).isTrue();
        assertThatThrownBy(() -> templates.shared(other, key)).isInstanceOf(ResponseStatusException.class);
    }

    private long roomProject(String room, String title) {
        ChatRoom chat = ChatRoom.builder().roomId(room).name("모임").count(2L).build();
        em.persist(chat);
        for (Member member : List.of(me, other)) em.persist(new ChatRoomMember(member, chat));
        return projects.create(me, new ProjectApiFacade.Create(UUID.randomUUID(), title, "", room, null, null, null));
    }

    @Test void projectTasksUseRoomParticipantsAndRealTaskStatus() {
        long id = roomProject("planning", "여행");
        projects.add(me, id, new ProjectApiFacade.NewCard("기차표", null, other.getId()));
        em.flush();
        em.clear();
        assertThat(projects.list(other)).hasSize(1);
        ProjectApiFacade.Details view = projects.detail(other, id);
        assertThat(view.people()).hasSize(2);
        ProjectApiFacade.Card card = view.cards().get(0);
        assertThat(card.editable()).isTrue();
        assertThat(card.removable()).isFalse();
        em.clear();
        projects.move(other, id, card.id(), new ProjectApiFacade.Move("DOING","OPEN",card.revision()));
        assertThat(tasks.detail(me, "planning").tasks().get(0).state()).isEqualTo("DOING");
        assertThatThrownBy(() -> projects.unlink(other, id, card.id())).isInstanceOf(ResponseStatusException.class);
        em.createQuery("delete from ChatRoomMember c where c.member=:me").setParameter("me",me).executeUpdate();
        assertThat(projects.list(me)).isEmpty();
        assertThatThrownBy(() -> projects.detail(me,id)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void availableTasksAreScopedAndCanBeRelinkedWithoutDuplicating() {
        Todo mine = Todo.builder().member(me).content("기존 할 일").build();
        Todo hidden = Todo.builder().member(other).content("비공개").build();
        em.persist(mine);
        em.persist(hidden);
        long id = projects.create(me, new ProjectApiFacade.Create(UUID.randomUUID(), "내 계획", "", null, null, null, null));
        assertThat(projects.available(me, id, 0)).extracting(ProjectApiFacade.Candidate::body).containsExactly("기존 할 일");
        projects.attach(me, id, new ProjectApiFacade.Attach("TASK", mine.getId()));
        assertThat(projects.available(me, id, 0)).isEmpty();
        ProjectApiFacade.Card card = projects.detail(me, id).cards().get(0);
        projects.unlink(me, id, card.id());
        assertThat(projects.available(me, id, 0)).extracting(ProjectApiFacade.Candidate::id).containsExactly(mine.getId());
        projects.attach(me, id, new ProjectApiFacade.Attach("TASK", mine.getId()));
        assertThat(projects.detail(me, id).cards()).extracting(ProjectApiFacade.Card::taskId).containsExactly(mine.getId());
        assertThatThrownBy(() -> projects.attach(me,id,new ProjectApiFacade.Attach("TASK",hidden.getId())))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test void roomProjectCanOnlyLinkTasksFromThatRoom() {
        long id = roomProject("kt", "모임");
        tasks.create(me, "kt", new TaskEdit("책",me.getId(),null));
        List<ProjectApiFacade.Candidate> list = projects.available(other, id, 0);
        assertThat(list).hasSize(1);
        projects.attach(other, id, new ProjectApiFacade.Attach("TASK",list.get(0).id()));
        ProjectApiFacade.Card card = projects.detail(other,id).cards().get(0);
        assertThat(card.editable()).isFalse();
        assertThat(card.removable()).isTrue();
        assertThatThrownBy(() -> projects.cardDescription(other, id, card.id(),
                new ProjectApiFacade.CardEdit("수정", card.itemRevision()))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> projects.move(other, id, card.id(), new ProjectApiFacade.Move("DONE","OPEN",card.revision())))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test void projectResourcesCheckPermissionsOnEachRead() {
        Memo memo = Memo.builder().title("원본").content("내용").color(MemoColor.AMBER).owner(me).build();
        em.persist(memo);
        Board board = Board.builder().member(other).content("본문").build();
        em.persist(board);
        when(visibility.canViewBoard(any(),eq(me))).thenReturn(true);
        long id = projects.create(me, new ProjectApiFacade.Create(UUID.randomUUID(), "개인", "", null, null, null, null));
        projects.attach(me,id,new ProjectApiFacade.Attach("MEMO",memo.getId()));
        projects.attach(me,id,new ProjectApiFacade.Attach("BOARD",board.getId()));
        projects.attach(me,id,new ProjectApiFacade.Attach("BOARD",board.getId()));
        assertThat(projects.detail(me,id).links()).hasSize(2);
        when(visibility.canViewBoard(any(),eq(me))).thenReturn(false);
        List<ProjectApiFacade.Link> links = projects.detail(me,id).links();
        assertThat(links).extracting(ProjectApiFacade.Link::title).containsExactly("원본");
        projects.unlink(me,id,links.get(0).id());
        assertThat(projects.detail(me,id).links()).isEmpty();
        assertThat(projects.history(me,id)).extracting(ProjectApiFacade.Change::text)
                .containsExactly("메모 연결 해제","게시글 연결","메모 연결");
        assertThat(em.find(Memo.class,memo.getId())).isNotNull();
        assertThatThrownBy(() -> projects.detail(other,id)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void otherMembersCannotClonePrivateTemplatesOrRevokedLinks() {
        long id = templates.save(me, null, new TemplateLibrary.Document("할 일", "- [ ] 공부", 0));
        ProjectApiFacade.Create direct = new ProjectApiFacade.Create(UUID.randomUUID(), null, null, null, id, null, null);
        assertThatThrownBy(() -> projects.create(other, direct)).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        templates.share(me, id, new TemplateLibrary.Share(true, 0));
        TemplateLibrary.Summary summary = templates.list(me).get(0);
        UUID token = UUID.fromString(summary.shareKey());
        assertThat(templates.shared(other, token).body()).isEqualTo("- [ ] 공부");
        templates.share(me, id, new TemplateLibrary.Share(false, summary.revision()));
        ProjectApiFacade.Create input = new ProjectApiFacade.Create(UUID.randomUUID(), null, null, null, null, token, null);
        assertThatThrownBy(() -> projects.create(other, input)).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test void roomParticipantsCannotLinkPrivateMemos() {
        long id = roomProject("meeting", "팀");
        Memo memo = Memo.builder().owner(me).title("개인").content("내용").color(MemoColor.AMBER).build();
        em.persist(memo);
        assertThatThrownBy(() -> projects.attach(me, id, new ProjectApiFacade.Attach("MEMO", memo.getId())))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test void concurrentNoteUpdatesDoNotOverwriteTheLastSave() {
        long id = projects.create(me, new ProjectApiFacade.Create(UUID.randomUUID(), "여름", "", null, null, null, null));
        projects.update(me, id, new ProjectApiFacade.Note("여름", "메모", 0));
        em.flush();
        assertThatThrownBy(() -> projects.update(me, id, new ProjectApiFacade.Note("여름", "다른 메모", 0)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Autowired spring.study.studio.activity.ChallengeReminders reminders;

    @Test void privateChecksRequireAdditionalConsentAndDayDetailsStayPersonal() {
        UUID code = challenge(null,false);
        challenges.check(me,code,new ChallengeApiFacade.Check(true,"메모",null));
        profiles.save(me,new ProfileApiFacade.Edit("","",true,null,null,null,null,-1));
        em.flush();
        assertThat(profiles.preview(me).activity().total()).isZero();
        assertThat(profiles.day(me,ServiceTime.today(),"all")).hasSize(1);
        ActivityHistory.History tasksOnly = profiles.activity(me,"tasks");
        assertThat(tasksOnly.total()).isZero();
        assertThat(tasksOnly.streak().current()).isZero();
        assertThat(tasksOnly.streak().longest()).isZero();
        assertThat(profiles.activity(me,"checks").streak().current()).isOne();
        assertThat(profiles.day(other,ServiceTime.today(),"all")).isEmpty();
        profiles.save(me,new ProfileApiFacade.Edit("","",true,null,null,null,null,0,true,false,null,List.of()));
        assertThat(profiles.preview(me).activity().total()).isOne();
    }

    @Test void restrictedDaysRotatedInvitesAndPagedParticipants() {
        LocalDate date = ServiceTime.today();
        UUID code = UUID.fromString(challenges.create(me,new ChallengeApiFacade.Create("매주","오늘",date,14,null,true,
                Integer.toString(date.getDayOfWeek().getValue()))));
        for(int i=3;i<=23;i++) challenges.participate(user("참가"+i,i),code,true);
        ChallengeApiFacade.Detail page = challenges.detail(me,code);
        assertThat(page.challenge().days()).isEqualTo(2);
        assertThat(page.people()).hasSize(20);
        assertThat(page.peopleCount()).isEqualTo(22);
        assertThat(challenges.detail(me,code,1).people()).hasSize(2);
        challenges.reminder(me,code,new ChallengeApiFacade.Reminder("00:00"));
        reminders.send();
        reminders.send();
        verify(alerts,times(1)).createUngrouped(eq(me),anyString(),any(),anyString());
        UUID newCode = UUID.fromString(challenges.rotate(me,code));
        assertThat(challenges.detail(me,newCode).peopleCount()).isEqualTo(22);
        assertThatThrownBy(()->challenges.detail(other,code)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void projectDraftBelongsToItsWriterAndRestoresAfterConflict() {
        long id = roomProject("draft", "처음");
        UUID key = UUID.randomUUID();
        projects.draft(other,id,new ProjectApiFacade.Draft(key,"처음","내 초안",0,null));
        projects.update(me,id,new ProjectApiFacade.Note("처음","다른 사용자 변경",0));
        em.flush();
        assertThat(projects.drafts(me,id)).isEmpty();
        assertThat(projects.drafts(other,id).get(0).body()).isEqualTo("내 초안");
        projects.update(other,id,new ProjectApiFacade.Note("처음","병합",1,key));
        assertThat(projects.drafts(other,id)).isEmpty();
        assertThat(projects.history(me,id)).hasSize(2);
        assertThat(projects.detail(me,id).body()).isEqualTo("병합");
    }

    @Test void draftRetentionIsPerWriterAndReusesTheSameEditKey() {
        long id = roomProject("retention", "처음");
        UUID key = UUID.randomUUID();
        projects.draft(other, id, new ProjectApiFacade.Draft(key, "원본", "", 0, null));
        projects.draft(other, id, new ProjectApiFacade.Draft(key, "수정", "", 0, null));
        for (int i = 0; i < 6; i++) {
            projects.draft(me, id, new ProjectApiFacade.Draft(UUID.randomUUID(), "초안" + i, "", 0, null));
        }

        assertThat(projects.drafts(me, id)).extracting(ProjectApiFacade.Draft::title)
                .containsExactly("초안5", "초안4", "초안3", "초안2", "초안1");
        assertThat(projects.drafts(other, id)).extracting(ProjectApiFacade.Draft::title).containsExactly("수정");
    }

    @Test void cardOrderAndTemplateExportPreserveDueOffsetsAndSkipLinkedContent() {
        long id=projects.create(me,new ProjectApiFacade.Create(UUID.randomUUID(),"첫 주","준비",null,null,null,null));
        projects.add(me,id,new ProjectApiFacade.NewCard("월",ServiceTime.today(),null));
        projects.add(me,id,new ProjectApiFacade.NewCard("수",ServiceTime.today().plusDays(2),null));
        List<ProjectApiFacade.Card> cards = projects.detail(me,id).cards();
        projects.cardDescription(me,id,cards.get(0).id(),new ProjectApiFacade.CardEdit("- [ ] 확인",0));
        projects.position(me,id,cards.get(0).id(),new ProjectApiFacade.Position(cards.get(1).id()));
        assertThat(projects.export(me,id).body()).isEqualTo("준비\n- [ ] 수 @+2\n- [ ] 월 @+0");
        projects.archive(me,id,new ProjectApiFacade.Archive(true));
        assertThat(projects.list(me).get(0).archived()).isTrue();
        assertThat(projects.detail(me,id).cards().get(1).description()).isEqualTo("- [ ] 확인");
    }

    @Test void versionHistoryAndSearchReadOnlyMyOwnContent() {
        long id = templates.save(me,null,new TemplateLibrary.Document("독서","초기 내용",0));
        templates.save(me,id,new TemplateLibrary.Document("읽기","새 내용",0));
        TemplateLibrary.Snapshot snap = templates.revisions(me,id).get(0);
        assertThat(templates.snapshot(me,id,snap.id()).body()).isEqualTo("초기 내용");
        em.flush();
        assertThatThrownBy(() -> templates.preview(me,id,null,ServiceTime.today(),0L))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> projects.create(me,new ProjectApiFacade.Create(UUID.randomUUID(),null,null,null,id,null,null,0L)))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(profiles.posts(me,"검색",1)).isEmpty();
        assertThatThrownBy(()->templates.snapshot(other,id,snap.id())).isInstanceOf(ResponseStatusException.class);
    }

    private UUID challenge(String room, boolean link) {
        return UUID.fromString(challenges.create(me,
                new ChallengeApiFacade.Create("한 줄", "오늘 배운 내용", null, 7, room, link)));
    }

    @Test void personalChallengeChecksAreIdempotentAndPrivate() {
        UUID code = challenge(null, false);
        challenges.check(me, code, new ChallengeApiFacade.Check(true, "처음", null));
        challenges.check(me, code, new ChallengeApiFacade.Check(true, "수정", null));
        assertThat(challenges.list(other)).isEmpty();
        assertThat(challenges.list(me).get(0).today()).isTrue();
        em.flush();
        em.clear();
        ChallengeApiFacade.Detail view = challenges.detail(me, code);
        assertThat(view.history()).containsExactly(new ChallengeApiFacade.Entry(ServiceTime.today(), "수정", null));
        assertThat(view.streak().current()).isOne();
        assertThat(view.people().get(0).count()).isOne();
        challenges.check(me, code, new ChallengeApiFacade.Check(false, null, null));
        assertThat(challenges.detail(me, code).history()).isEmpty();
        assertThatThrownBy(() -> challenges.detail(other, code)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void roomMembershipIsCheckedAgainEvenForEnrolledMembers() {
        ChatRoom chat = ChatRoom.builder().roomId("daily").name("기록").count(2L).build();
        chat.setHostId(other.getId());
        em.persist(chat);
        for (Member m : List.of(me, other)) em.persist(ChatRoomMember.builder().member(m).room(chat).build());
        UUID key = challenge("daily", false);
        assertThat(challenges.list(other)).hasSize(1);
        assertThat(challenges.detail(other, key).challenge().canClose()).isTrue();
        challenges.participate(other, key, true);
        challenges.check(other, key, new ChallengeApiFacade.Check(true, "완료", null));
        assertThat(challenges.detail(me, key).people()).hasSize(2);
        em.createQuery("delete from ChatRoomMember c where c.member=:other").setParameter("other", other).executeUpdate();
        em.flush();
        em.clear();
        assertThat(challenges.list(other)).isEmpty();
        assertThat(challenges.detail(me, key).people()).hasSize(1);
        assertThatThrownBy(() -> challenges.detail(other, key)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void leavingAfterCheckingInDoesNotExposeTheCheckToRemainingParticipants() {
        UUID code = challenge(null, true);
        challenges.participate(other, code, true);
        challenges.check(other, code, new ChallengeApiFacade.Check(true, "오늘의 한 줄", null));
        challenges.participate(other, code, false);
        em.flush();
        em.clear();
        ChallengeApiFacade.Detail detail = challenges.detail(me, code);
        assertThat(detail.people()).singleElement().satisfies(p -> {
            assertThat(p.name()).isEqualTo(me.getName());
            assertThat(p.note()).isNull();
        });
        assertThat(detail.history()).isEmpty();
        assertThat(profiles.activity(other).total()).isOne();
    }

    @Test void linkPreviewDoesNotExposeMembersAndClosedChallengeCannotBeChanged() {
        UUID code = challenge(null, true);
        challenges.check(me, code, new ChallengeApiFacade.Check(true,"기록",null));
        assertThat(challenges.detail(other, code).people()).isEmpty();
        challenges.participate(other, code, true);
        assertThat(challenges.detail(other, code).people()).hasSize(2);
        challenges.participate(other, code, false);
        assertThat(challenges.detail(other, code).people()).isEmpty();
        challenges.close(me, code);
        challenges.close(me, code);
        ChallengeApiFacade.Detail result = challenges.detail(me, code);
        assertThat(result.challenge().ends()).isEqualTo(ServiceTime.today());
        assertThat(result.challenge().days()).isOne();
        assertThat(result.streak().current()).isOne();
        assertThat(result.people().get(0).streak()).isOne();
        assertThat(result.challenge().ended()).isTrue();
        assertThatThrownBy(() -> challenges.check(me, code, new ChallengeApiFacade.Check(true,"새 기록",null)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test void previewsUseDraftOnlyAndRespectBothProfileAndBoardVisibility() {
        Board board = Board.builder().member(me).content("팔로워 글").build();
        board.changeVisibility(spring.study.common.entity.CommonVisibility.PRIVATE);
        em.persist(board);
        when(visibility.canPreviewBoard(board,me)).thenReturn(true);
        ProfileApiFacade.Edit input = new ProfileApiFacade.Edit("저장 전","",false,board.getId(),null,null,null,-1);
        assertThat(profiles.preview(me,input,false).board()).isNull();
        assertThat(profiles.preview(me,input,true).board().title()).isEqualTo("팔로워 글");
        me.changeVisibility(spring.study.common.entity.CommonVisibility.PRIVATE);
        var hidden = profiles.preview(me, input, false);
        assertThat(hidden.hidden()).isTrue();
        assertThat(hidden.intro()).isEmpty();
        assertThat(profiles.preview(me,input,true).intro()).isEqualTo("저장 전");
        assertThat(profiles.view(me,null).revision()).isEqualTo(-1);
    }

    @Test void profileOnlyShowsSelectedSummariesAndAuthorizedPosts() {
        when(visibility.canViewMember(any(), any())).thenReturn(true);
        when(visibility.canPreviewBoard(any(), any())).thenReturn(true);
        when(visibility.canViewBoard(any(), any())).thenReturn(true);
        UUID code = challenge(null, true);
        challenges.check(me, code, new ChallengeApiFacade.Check(true,"내 인증",null));
        Todo todo = Todo.builder().member(me).completed(true).content("할 일").build();
        em.persist(todo);
        Board board = Board.builder().member(me).content("대표 글").build();
        em.persist(board);
        long project = projects.create(me, new ProjectApiFacade.Create(UUID.randomUUID(), "새해", "비밀", null, null, null, null));
        projects.attach(me, project, new ProjectApiFacade.Attach("TASK", todo.getId()));
        long template = templates.save(me, null, new TemplateLibrary.Document("노트","개인 원문",0));
        templates.share(me, template, new TemplateLibrary.Share(true,0));
        TemplateLibrary.Summary summary = templates.list(me).get(0);
        ProfileApiFacade.Options opts = profiles.options(me);
        assertThat(opts.challenges()).hasSize(1);
        assertThat(opts.templates()).hasSize(1);
        assertThat(opts.projects()).hasSize(1);
        assertThat(profiles.view(other, me.getId()).activity()).isNull();
        profiles.save(me, new ProfileApiFacade.Edit("소개","목표",true,board.getId(),project,summary.shareKey(),code.toString(),-1));
        ProfileApiFacade.Profile profile = profiles.view(other, me.getId());
        assertThat(profile.project().completed()).isOne();
        assertThat(profile.project().key()).isEmpty();
        assertThat(profiles.view(me, null).project().key()).isEqualTo(Long.toString(project));
        assertThat(profile.template().title()).isEqualTo("노트");
        assertThat(profile.board().title()).isEqualTo("대표 글");
        assertThat(profile.activity().total()).isOne();
        assertThat(profiles.activity(me).total()).isGreaterThanOrEqualTo(2);
        assertThat(profile.activity().days().get(0).tasks()).isNull();
        when(visibility.canPreviewBoard(any(), any())).thenReturn(false);
        templates.share(me, template, new TemplateLibrary.Share(false,summary.revision()));
        ProfileApiFacade.Profile revoked = profiles.view(other, me.getId());
        assertThat(revoked.template()).isNull();
        assertThat(revoked.board()).isNull();
    }

    @Test void projectSummaryCannotBePinnedByAnotherMember() {
        long project = projects.create(me, new ProjectApiFacade.Create(UUID.randomUUID(),"개인","",null,null,null,null));
        assertThatThrownBy(() -> profiles.save(other,new ProfileApiFacade.Edit("","",false,null,project,null,null,-1)))
                .isInstanceOf(ResponseStatusException.class);
    }
}
