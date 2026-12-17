package spring.study.studio;

import spring.study.common.trace.TraceFlow;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.*;
import spring.study.board.repository.BoardRepository;
import spring.study.chat.entity.*;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.*;
import spring.study.memo.dto.MemoContentRequestDto;
import spring.study.memo.entity.*;
import spring.study.memo.facade.MemoFacade;
import spring.study.notification.service.NotificationService;
import spring.study.organizer.CalendarService;
import spring.study.playground.component.RooftopRoom;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.studio.roof.*;
import spring.study.studio.ops.OpsStore;
import spring.study.admin.component.*;
import spring.study.playground.entity.BattleElement;
import spring.study.playground.entity.RoofRecord;
import spring.study.studio.social.*;
import spring.study.studio.video.*;
import spring.study.studio.work.*;
import java.time.*;
import java.util.List;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql=false,properties="spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(connection=EmbeddedDatabaseConnection.H2)
@Import({TraceFlow.class, Marks.class,VideoLibrary.class,VideoCatalog.class,PostShelf.class,Workspace.class,WorkspaceService.class,Discovery.class,CalendarService.class,
        CommunityActions.class,Meetings.class,RoomAccess.class,RoomCollaboration.class,MemberInteractions.class,SharedNotes.class,RoofActions.class,Raid.class,Cinema.class,
        OpsStore.class,ApiMetrics.class,DeploymentMetadata.class})
class StudioPersistenceTest {
    @Autowired EntityManager em;
    @Autowired VideoLibrary library;
    @Autowired VideoCatalog catalog;
    @Autowired PostShelf posts;
    @Autowired BoardRepository boards;
    @Autowired Workspace work;
    @Autowired CommunityActions community;
    @Autowired Meetings meetings;
    @Autowired SharedNotes notes;
    @Autowired RoofActions roof;
    @Autowired Cinema cinema;
    @Autowired OpsStore ops;
    @MockitoBean spring.study.board.service.BoardService boardSearch;
    @MockitoBean spring.study.studio.ops.OpsControls controls;
    @MockitoBean ActivitySummary activity;
    @MockitoBean RooftopRoom room;
    @MockitoBean NotificationService alerts;
    @MockitoBean VisibilityAccessPolicy visibility;
    @MockitoBean MemoFacade memos;
    private Member me,other;

    @BeforeEach void members() {
        me=user("owner",1);
        other=user("other",2);
    }

    private Member user(String name,int number) {
        var m=Member.builder().email(name+"@example.test").name(name).pwd("test-hash")
                .phone("0100000000"+number).birth("2000-01-01").profile("profile.png").role(Role.USER).build();
        em.persist(m);
        return m;
    }

    private int video(String title) {
        var v=new RecommendedVideo("https://vimeo.com/123",title,null,120,"자연");
        em.persist(v);
        return v.getId();
    }

    @Test void videosKeepPrivateHistoryAndSharedReactions() {
        int first=video("바다");
        int second=video("숲");
        library.progress(me,first,new VideoLibrary.Progress(21,120,10,false));
        library.like(me,first,true);
        library.comment(me,first,12,"파도");
        var list=library.playlist(me,null,"저녁",List.of(first,second));
        library.playlist(me,list.id(),"저녁",List.of(second,first));
        em.flush();
        em.clear();
        assertThat(library.playlists(me).get(0).tracks()).containsExactly(second,first);
        assertThat(library.playlists(other)).isEmpty();
        assertThat(catalog.list(me, "latest", "", "", 0, List.of(first, second, first, -1)))
                .extracting(VideoCatalog.Card::id).containsExactly(first, second);
        assertThat(catalog.list(other,"history","","",0,List.of())).isEmpty();
        var resume=catalog.list(me,"resume","바","자연",0,List.of()).get(0);
        assertThat(resume.elapsed()).isEqualTo(21);
        assertThat(resume.liked()).isTrue();
        assertThat(catalog.list(me,"popular","","",0,List.of()).get(0).id()).isEqualTo(first);
        assertThat(catalog.list(me,"liked","","",0,List.of())).hasSize(1);
        assertThat(library.comments(other,first,0).get(0).removable()).isFalse();
        library.progress(me, first, new VideoLibrary.Progress(180, 300, 5, false));
        var finished = catalog.list(me, "history", "", "", 0, List.of()).get(0);
        assertThat(finished.elapsed()).isEqualTo(120);
        assertThat(finished.finished()).isTrue();
        assertThat(catalog.list(me, "resume", "", "", 0, List.of())).isEmpty();
        assertThat(catalog.analytics(0)).contains(
                new VideoCatalog.Analytics(first, "바다", 1, 15, 100),
                new VideoCatalog.Analytics(second, "숲", 0, 0, 0));
        library.forget(me,first);
        assertThat(catalog.list(me,"history","","",0,List.of())).isEmpty();
    }

    @Test void photosSurviveHiddenStates() {
        var board=Board.builder().member(me).content("공개 전").build();
        board.setPublication("DRAFT");
        em.persist(board);
        em.persist(BoardImg.builder().board(board).imgSrc("photo.png").build());
        Long id=board.getId();
        em.flush();em.clear();
        assertThat(boards.findById(id)).isEmpty();
        assertThat(posts.list(other)).isEmpty();
        assertThat(posts.list(me).get(0).photos()).containsExactly("photo.png");
        posts.edit(me,id,new PostShelf.Edit("예약 글",CommonVisibility.PUBLIC,LocalDateTime.now().plusDays(1),false));
        em.flush();em.clear();
        assertThat(boards.findById(id)).isEmpty();
        posts.edit(me,id,new PostShelf.Edit("공개",CommonVisibility.PUBLIC,null,true));
        em.flush();em.clear();
        var live=boards.findById(id).orElseThrow();
        live.setPublication("TRASH");
        live.setReleaseAt(LocalDateTime.now().plusDays(30));
        em.flush();em.clear();
        assertThat(boards.findById(id)).isEmpty();
        posts.restore(me,id);
        em.flush();em.clear();
        assertThat(boards.findById(id)).isPresent();
        assertThat(work.relative(me,0).posts()).isOne();
    }

    @Test void focusCountsOnlyCompletedSessionsInEachCalendarWindow() {
        var midnight = LocalDateTime.of(2026, 12, 1, 0, 0);
        try (var time = mockStatic(ServiceTime.class)) {
            time.when(ServiceTime::now).thenReturn(midnight.minusDays(7));
            work.start(me, 15);
            time.when(ServiceTime::now).thenReturn(midnight.minusDays(6).minusMinutes(10));
            work.start(me, 10);
            time.when(ServiceTime::now).thenReturn(midnight.minusMinutes(25));
            work.start(me, 25);
            assertThat(work.focus(me).remaining()).isPositive();
            time.when(ServiceTime::now).thenReturn(midnight);
            assertThat(inOneQuery(() -> work.focus(me))).isEqualTo(new WorkspaceService.Focus(0, 0, 25, 35));
            assertThat(work.focus(other).week()).isZero();
            var next = work.start(me, 5);
            assertThat(next.today()).isEqualTo(25);
            assertThat(work.focus(me)).isEqualTo(next);
            work.cancel(me);
            assertThat(work.focus(me)).isEqualTo(new WorkspaceService.Focus(0, 0, 25, 35));
        }
    }

    @Test void roomListResolvesDirectNamesInOneQueryWithoutExposingOtherRooms() {
        var stranger = user("guest", 3);
        for (String code : List.of("pair", "alone", "group", "outside")) {
            var chat = ChatRoom.builder().roomId(code).name("group".equals(code) ? "모임" : me.getEmail() + " " + other.getEmail()).count(2L).build();
            em.persist(chat);
            if (!"outside".equals(code)) em.persist(ChatRoomMember.builder().room(chat).member(me).build());
            if (!"alone".equals(code)) em.persist(ChatRoomMember.builder().room(chat).member(other).build());
            if ("outside".equals(code)) em.persist(ChatRoomMember.builder().room(chat).member(stranger).build());
        }
        em.flush();
        em.clear();

        var rooms = inOneQuery(() -> community.rooms(me));
        assertThat(rooms).extracting(r -> r.id(), r -> r.name()).containsExactlyInAnyOrder(
                tuple("pair", "other"), tuple("alone", "대화방"), tuple("group", "모임"));
    }

    private <T> T inOneQuery(Supplier<T> query) {
        var stats = em.unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long before = stats.getPrepareStatementCount();
            T result = query.get();
            assertThat(stats.getPrepareStatementCount() - before).isOne();
            return result;
        } finally {
            stats.setStatisticsEnabled(enabled);
        }
    }

    @Test void roomAccessAndAssignedTasks() {
        var chat=ChatRoom.builder().roomId("team").name("모임").count(2L).build();
        chat.setHostId(me.getId());
        em.persist(chat);
        for(var m:List.of(me,other)) em.persist(ChatRoomMember.builder().member(m).room(chat).build());
        em.persist(ChatMessage.builder().id("test").room(chat).member(me).type(MessageType.TALK).message("모여요").build());
        em.flush();em.clear();
        community.notice(me,"team",new CommunityActions.Note("공지"));
        community.pin(me,"test",true);
        community.create(me,"team",new CommunityActions.TaskEdit("읽기",other.getId(),ServiceTime.today()));
        assertThat(community.rooms(me)).hasSize(1);
        var details=community.detail(other,"team");
        assertThat(details.pins()).hasSize(1);
        assertThat(details.host()).isFalse();
        assertThat(details.announcement()).isEqualTo("공지");
        var task = details.tasks().get(0);
        assertThat(task.editable()).isTrue();
        assertThat(task.removable()).isFalse();
        community.update(other,task.id(),true);
        assertThat(work.relative(other,0).entries()).anyMatch(e->e.kind().equals("그룹 완료"));
        assertThat(work.discover(other, "")).noneMatch(s -> s.title().equals("내 그룹 할 일"));
        assertThatThrownBy(() -> community.remove(other, task.id())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->community.detail(user("outside",3),"team")).isInstanceOf(ResponseStatusException.class);
    }

    @Test void reactionsRespectTargetAndViewerAndHideWithPinnedMessages() {
        var board = Board.builder().member(me).content("글").build();
        em.persist(board);
        String key = board.getId().toString();
        when(visibility.canViewBoard(board, me)).thenReturn(true);
        var chat = ChatRoom.builder().roomId("shared").name("모임").count(2L).build();
        em.persist(chat);
        for (var member : List.of(me, other)) em.persist(ChatRoomMember.builder().member(member).room(chat).build());
        var message = ChatMessage.builder().id(key).room(chat).member(me).type(MessageType.TALK).message("공유 https://example.test/item.pdf").build();
        em.persist(message);

        community.pin(me, key, true);
        community.react(me, "board", key, "👏");
        community.react(me, "chat", key, "👍");
        assertThat(community.react(other, "chat", key, "👍").counts()).containsOnly(entry("👍", 2L));
        var changed = community.react(other, "chat", key, "😂");
        assertThat(changed.mine()).isEqualTo("😂");
        assertThat(changed.counts()).containsOnly(entry("👍", 1L), entry("😂", 1L));
        assertThat(community.reactions(me, "chat", key, "👏").mine()).isEqualTo("👍");
        assertThat(community.react(me, "chat", key, "").mine()).isNull();
        assertThat(community.reactions(me, "board", key, null).counts()).containsOnly(entry("👏", 1L));

        em.persist(ChatMessageHidden.builder().message(message).member(other).hiddenAt(ServiceTime.now()).build());
        em.flush();
        em.clear();
        assertThat(community.detail(me, "shared").pins()).hasSize(1);
        assertThat(community.detail(other, "shared").pins()).isEmpty();
        assertThat(community.resources(me, "shared", 0)).hasSize(1);
        assertThat(community.resources(other, "shared", 0)).isEmpty();
        assertThat(work.discover(me, "공유")).anyMatch(s -> s.title().equals("참여 중인 대화"));
        assertThat(work.discover(other, "공유")).noneMatch(s -> s.title().equals("참여 중인 대화"));
        assertThatThrownBy(() -> community.reactions(other, "chat", key, null)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void meetingRepliesAndNotesStayInTheRoom() {
        var room = ChatRoom.builder().roomId("plan").name("친구").count(2L).build();
        em.persist(room);
        for (var m : List.of(me, other)) em.persist(ChatRoomMember.builder().member(m).room(room).build());
        var poll = new ChatPoll(room, "산책", ServiceTime.now().minusDays(1), List.of("숲", "호수"));
        poll.createdBy(me.getId());
        poll.confirm(0, ServiceTime.now().plusMinutes(15));
        em.persist(poll);
        meetings.reply(other, "plan", poll.getId(), "YES");
        meetings.reply(other, "plan", poll.getId(), "NO");
        meetings.edit(other, "plan", poll.getId(), 0L, "물 준비", null);
        var card = meetings.list(me, "plan", 0).get(0);
        assertThat(card.replies()).singleElement().satisfies(r -> assertThat(r.answer()).isEqualTo("NO"));
        assertThat(card.notes()).isEqualTo("물 준비");
        meetings.remind(poll.getId());
        meetings.remind(poll.getId());
        verify(alerts, times(1)).createUngrouped(eq(me), anyString(), any(), eq("plan"));
        verifyNoMoreInteractions(alerts);
        assertThatThrownBy(() -> meetings.edit(me, "plan", poll.getId(), 0L, "덮어쓰기", null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test void onlyTheOwnerMayGrantEdit() {
        var memo=Memo.builder().title("비공개").content("원본").color(MemoColor.AMBER).owner(me).build();
        em.persist(memo);
        long id=memo.getId();
        notes.share(me,id,new SharedNotes.Share(other.getEmail(),"EDIT"));
        notes.folder(other,id,new SharedNotes.Folder("연구"));
        assertThat(notes.notes(other).get(0).folder()).isEqualTo("연구");
        assertThat(notes.notes(me).get(0).folder()).isNull();
        var data=new MemoContentRequestDto("변경","변경",0L,null);
        notes.save(other,id,data);
        verify(memos).saveDraft(id,data,me);
        notes.share(me,id,new SharedNotes.Share(other.getEmail(),"READ"));
        assertThatThrownBy(()->notes.save(other,id,data)).isInstanceOf(ResponseStatusException.class);
        verifyNoMoreInteractions(memos);
    }

    @Test void cinemaControlAndVoting() {
        when(room.onlineId(anyLong())).thenReturn("live");
        int first=video("바다"),second=video("숲");
        var view=cinema.change(me,new Cinema.Command("select",first,0,0));
        cinema.change(me,new Cinema.Command("play",first,12,view.revision()));
        var guest=cinema.state(other);
        assertThat(guest.host()).isFalse();
        assertThat(guest.position()).isGreaterThanOrEqualTo(12);
        assertThatThrownBy(()->cinema.change(other,new Cinema.Command("pause",first,0,view.revision())))
                .isInstanceOf(ResponseStatusException.class);
        cinema.change(other,new Cinema.Command("vote",second,0,view.revision()));
        cinema.change(other,new Cinema.Command("vote",second,0,view.revision()));
        assertThat(cinema.state(me).votes().get(0).count()).isOne();
        assertThat(cinema.change(me,new Cinema.Command("next",0,0,view.revision())).film().id()).isEqualTo(second);
    }

    @Test void invitationIsRequiredToSeeGarden() {
        assertThat(roof.profile(me).coins()).isZero();
        roof.change(me,new RoofActions.Change("invite",0,0,other.getEmail()));
        assertThat(roof.visit(other,me.getId()).tiles()).hasSize(20);
        roof.change(me,new RoofActions.Change("revoke",0,0,other.getEmail()));
        assertThatThrownBy(()->roof.visit(other,me.getId())).isInstanceOf(ResponseStatusException.class);
    }

    @Test void aQuestCanOnlyBeCollectedOnceAndSpendingIsIsolated() {
        var match=new RoofRecord("battle",me,ServiceTime.now(),"win",60);
        match.match(5,true,null,"연습",BattleElement.WATER,BattleElement.FIRE);
        em.persist(match);
        var profile=roof.profile(me);
        assertThat(profile.level()).isEqualTo(2);
        assertThat(profile.titles()).contains("첫 승의 별");
        var claim=new RoofActions.Change("claim",0,0,null);
        roof.change(me,claim);
        assertThat(roof.profile(me).coins()).isEqualTo(10);
        roof.change(me,new RoofActions.Change("buy",0,0,null));
        roof.change(me,new RoofActions.Change("wear",0,0,null));
        var equipped=roof.profile(me);
        assertThat(equipped.coins()).isZero();
        assertThat(equipped.badge()).isNotEmpty();
        assertThat(roof.profile(other).badge()).isEmpty();
        assertThatThrownBy(()->roof.change(me,claim)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void dailyVisitsAreDeduplicatedAndDeploymentsAreUpdatedInPlace() {
        when(activity.members(ServiceTime.today())).thenReturn(java.util.Set.of(me.getId(),other.getId()));
        Long key=ops.capture(null,2048L);
        ops.capture(key,null);
        ops.flag("club",false);
        ops.flag("club",true);
        ops.audit(me.getId(),"PUT /api/studio/admin/flags/{name}",200);
        em.flush();em.clear();
        assertThat(ops.list("build",20)).hasSize(1);
        assertThat(ops.list("size",20).get(0).amount()).isEqualTo(2048);
        assertThat(ops.list("flag",20)).singleElement().satisfies(f->assertThat(f.amount()).isOne());
        assertThat(ops.list("audit",20).get(0).actor()).isEqualTo(me.getId());
        assertThat(ops.audience().mau()).isEqualTo(2);
        assertThat(ops.audience().dau()).isEqualTo(2);
    }

    @Test void deletedPostLeavesTheDueQueueWhenPermanentlyRemoved() {
        var board=Board.builder().member(me).content("만료").build();
        board.setPublication("TRASH");
        board.setReleaseAt(ServiceTime.now().minusDays(1));
        em.persist(board);
        long id=board.getId();
        em.flush();em.clear();
        assertThat(posts.due()).contains(id);
        assertThat(posts.list(me)).isEmpty();
        var hidden=boards.includingArchived(me.getId()).get(0);
        boards.delete(hidden);
        em.flush();em.clear();
        assertThat(posts.due()).doesNotContain(id);
        assertThat(boards.includingArchived(me.getId())).isEmpty();
    }
}
