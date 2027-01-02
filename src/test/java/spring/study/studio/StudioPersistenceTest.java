package spring.study.studio;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import spring.study.H2JpaTest;
import spring.study.admin.component.*;
import spring.study.board.entity.*;
import spring.study.board.repository.BoardRepository;
import spring.study.chat.entity.*;
import spring.study.common.dto.Reactions;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.time.ServiceTime;
import spring.study.common.trace.TraceFlow;
import spring.study.member.entity.*;
import spring.study.memo.dto.MemoContentRequestDto;
import spring.study.memo.dto.MemoDraft;
import spring.study.memo.dto.MemoResponseDto;
import spring.study.memo.dto.MemoSaveStatusDto;
import spring.study.memo.entity.*;
import spring.study.memo.facade.MemoApiFacade;
import spring.study.memo.service.MemoDraftService;
import spring.study.memo.service.MemoService;
import spring.study.notification.service.NotificationService;
import spring.study.organizer.CalendarService;
import spring.study.playground.component.RooftopRoom;
import spring.study.playground.entity.BattleElement;
import spring.study.playground.entity.RoofRecord;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.studio.facade.CollaborationFacade;
import spring.study.studio.facade.DiscoveryApiFacade;
import spring.study.studio.facade.ReactionApiFacade;
import spring.study.studio.facade.VideoNoteApiFacade;
import spring.study.studio.facade.WorkspaceApiFacade;
import spring.study.studio.ops.OpsStore;
import spring.study.studio.ops.WorkReview;
import spring.study.studio.roof.*;
import spring.study.studio.social.*;
import spring.study.studio.video.*;
import spring.study.studio.work.*;
import spring.study.todo.service.TodoService;

import java.time.*;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@H2JpaTest
@Import({TraceFlow.class, Marks.class, VideoLibrary.class, VideoCatalog.class, VideoNotes.class, VideoNoteApiFacade.class,
        PostShelf.class, Workspace.class, WorkspaceService.class, Discovery.class, CalendarService.class,
        DiscoveryApiFacade.class, WorkspaceApiFacade.class, CommunityActions.class, ReactionApiFacade.class,
        spring.study.favorite.component.BoardReactions.class, spring.study.favorite.service.FavoriteService.class,
        spring.study.member.service.MemberService.class,
        CollaborationFacade.class, Meetings.class, RoomAccess.class, RoomCollaboration.class, MemberInteractions.class,
        SharedNotes.class, MemoApiFacade.class, RoofActions.class, Raid.class, Cinema.class,
        spring.study.studio.ops.WorkReview.class, OpsStore.class, ApiMetrics.class, DeploymentMetadata.class})
class StudioPersistenceTest {
    @Autowired EntityManager em;
    @Autowired VideoLibrary library;
    @Autowired VideoNotes videoNotes;
    @Autowired VideoNoteApiFacade videoNoteApiFacade;
    @MockitoBean TodoService todos;
    @Autowired VideoCatalog catalog;
    @Autowired PostShelf posts;
    @Autowired BoardRepository boards;
    @Autowired Workspace work;
    @Autowired WorkspaceApiFacade workspace;
    @Autowired CommunityActions community;
    @Autowired Meetings meetings;
    @Autowired CollaborationFacade collaboration;
    @Autowired SharedNotes notes;
    @Autowired RoofActions roof;
    @Autowired Cinema cinema;
    @Autowired OpsStore ops;
    @Autowired spring.study.studio.ops.WorkReview review;

    @Test void adminReviewQueriesWorkOnAnEmptyQueue() {
        WorkReview.Summary stats = review.summary();
        assertThat(stats.checks().values()).containsOnly(0L);
        assertThat(stats.usage().values()).containsOnly(0L);
        assertThat(stats.waiting()).isEmpty();
    }
    @MockitoBean spring.study.board.service.BoardService boardSearch;
    @MockitoBean spring.study.studio.ops.OpsControls controls;
    @MockitoBean ActivitySummary activity;
    @MockitoBean RooftopRoom room;
    @MockitoBean spring.study.chat.client.ChatChanges changes;
    @MockitoBean NotificationService alerts;
    @MockitoBean VisibilityAccessPolicy visibility;
    @Autowired MemoApiFacade memos;
    @MockitoBean MemoService database;
    @MockitoBean MemoDraftService drafts;
    private Member me,other;

    @BeforeEach void members() {
        when(alerts.createUngrouped(any(),anyString(),any(),anyString())).thenAnswer(x -> new spring.study.notification.entity.Notification());
        me=user("owner",1);
        other=user("other",2);
    }

    private Member user(String name,int number) {
        Member m = Member.builder().email(name+"@example.test").name(name).pwd("test-hash")
                .phone("0100000000"+number).birth("2000-01-01").profile("profile.png").role(Role.USER).build();
        em.persist(m);
        return m;
    }

    private int video(String title) {
        RecommendedVideo v = new RecommendedVideo("https://vimeo.com/123",title,null,120,"자연");
        em.persist(v);
        return v.getId();
    }

    @Test void privateVideoNotesKeepTheirTimestampWhenTheVideoIsRemoved() {
        int id = video("바다");
        when(database.create(any(), eq(me))).thenReturn(
                new MemoResponseDto(4L, "바다", "기록", MemoColor.MINT, false, 0L, null, null));
        videoNoteApiFacade.add(me, id, new VideoNotes.Edit(12, "기록", false));
        verify(database).create(argThat(m -> m.content().endsWith("/recommendation?id=" + id + "&t=12")), eq(me));
        videoNoteApiFacade.add(me, id, new VideoNotes.Edit(30, "복습", true));
        verify(todos).create("복습", null, me, "/recommendation?id=" + id + "&t=30");
        assertThat(videoNotes.links(me)).containsExactly(new VideoNotes.Link(4L, id, 12, true));
        assertThat(videoNotes.links(other)).isEmpty();
        assertThatThrownBy(() -> videoNoteApiFacade.add(me, id, new VideoNotes.Edit(121, "시간 초과", false)))
                .isInstanceOf(ResponseStatusException.class);
        em.remove(em.find(RecommendedVideo.class, id));
        em.flush();
        em.clear();
        assertThat(videoNotes.links(me)).containsExactly(new VideoNotes.Link(4L, id, 12, false));
    }

    @Test void homeLayoutOnlyAffectsItsOwnerAndRejectsRepeatedSections() {
        WorkspaceService.Layout defaults = work.layout(me);
        WorkspaceService.Layout layout = new WorkspaceService.Layout(List.of(6, 4, 3, 5, 2, 1, 0), List.of(6, 0));
        work.layout(me, layout);
        em.flush();
        em.clear();
        assertThat(work.layout(me)).isEqualTo(layout);
        assertThat(work.layout(other)).isEqualTo(defaults);
        assertThatThrownBy(() -> work.layout(me, new WorkspaceService.Layout(List.of(0, 1, 2, 3, 4, 5, 5), List.of())))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test void videosKeepPrivateHistoryAndSharedReactions() {
        int first=video("바다");
        int second=video("숲");
        library.progress(me,first,new VideoLibrary.Progress(21,120,10,false));
        library.like(me,first,true);
        library.comment(me,first,12,"파도");
        VideoLibrary.Playlist list = library.playlist(me,null,"저녁",List.of(first,second));
        library.playlist(me,list.id(),"저녁",List.of(second,first));
        em.flush();
        em.clear();
        assertThat(library.playlists(me).get(0).tracks()).containsExactly(second,first);
        assertThat(library.playlists(other)).isEmpty();
        assertThat(catalog.list(me, "latest", "", "", 0, List.of(first, second, first, -1)))
                .extracting(VideoCatalog.Card::id).containsExactly(first, second);
        assertThat(catalog.list(other,"history","","",0,List.of())).isEmpty();
        VideoCatalog.Card resume = catalog.list(me,"resume","바","자연",0,List.of()).get(0);
        assertThat(resume.elapsed()).isEqualTo(21);
        assertThat(resume.liked()).isTrue();
        assertThat(catalog.list(me,"popular","","",0,List.of()).get(0).id()).isEqualTo(first);
        assertThat(catalog.list(me,"liked","","",0,List.of())).hasSize(1);
        assertThat(library.comments(other,first,0).get(0).removable()).isFalse();
        library.progress(me, first, new VideoLibrary.Progress(180, 300, 5, false));
        VideoCatalog.Card finished = catalog.list(me, "history", "", "", 0, List.of()).get(0);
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
        Board board = Board.builder().member(me).content("공개 전").build();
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
        Board live = boards.findById(id).orElseThrow();
        live.setPublication("TRASH");
        live.setReleaseAt(LocalDateTime.now().plusDays(30));
        em.flush();em.clear();
        assertThat(boards.findById(id)).isEmpty();
        posts.restore(me,id);
        em.flush();em.clear();
        assertThat(boards.findById(id)).isPresent();
        assertThat(work.relative(me,0).getBody().fields().posts()).isOne();
    }

    @Test void focusCountsOnlyCompletedSessionsInEachCalendarWindow() {
        LocalDateTime midnight = LocalDateTime.of(2026, 12, 1, 0, 0);
        try (MockedStatic<ServiceTime> time = mockStatic(ServiceTime.class)) {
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
            WorkspaceService.Focus next = work.start(me, 5);
            assertThat(next.today()).isEqualTo(25);
            assertThat(work.focus(me)).isEqualTo(next);
            work.cancel(me);
            assertThat(work.focus(me)).isEqualTo(new WorkspaceService.Focus(0, 0, 25, 35));
        }
    }

    @Test void roomListResolvesDirectNamesInOneQueryWithoutExposingOtherRooms() {
        Member stranger = user("guest", 3);
        for (String code : List.of("pair", "alone", "group", "outside")) {
            ChatRoom chat = ChatRoom.builder().roomId(code).name("group".equals(code)
                    ? "모임" : me.getEmail() + " " + other.getEmail()).count(2L).build();
            em.persist(chat);
            if (!"outside".equals(code)) em.persist(ChatRoomMember.builder().room(chat).member(me).build());
            if ("pair".equals(code) || "alone".equals(code)) {
                em.persist(ChatRoomMember.builder().room(chat).member(stranger).build());
            }
            if (!"alone".equals(code)) em.persist(ChatRoomMember.builder().room(chat).member(other).build());
            if ("outside".equals(code)) em.persist(ChatRoomMember.builder().room(chat).member(stranger).build());
        }
        em.flush();
        em.clear();

        List<RoomAccess.Room> rooms = inOneQuery(() -> community.rooms(me));
        assertThat(rooms).extracting(r -> r.id(), r -> r.name()).containsExactlyInAnyOrder(
                tuple("pair", "other"), tuple("alone", "1대1 대화"), tuple("group", "모임"));
    }

    private <T> T inOneQuery(Supplier<T> query) {
        Statistics stats = em.unwrap(Session.class).getSessionFactory().getStatistics();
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

    private ChatRoom groupRoom(String id, Member host) {
        ChatRoom chat = ChatRoom.builder().roomId(id).name("모임").count(2L).build();
        if (host != null) chat.setHostId(host.getId());
        em.persist(chat);
        for (Member member : List.of(me, other)) em.persist(new ChatRoomMember(member, chat));
        return chat;
    }

    private ChatPoll meeting(ChatRoom room, LocalDateTime start) {
        ChatPoll poll = new ChatPoll(room, "스터디", ServiceTime.now().minusDays(1), List.of("토", "일"));
        poll.createdBy(me.getId());
        poll.confirm(0, start);
        em.persist(poll);
        return poll;
    }

    @Test void collaborativeWorkflow() {
        ChatPoll poll = meeting(groupRoom("collab", me), ServiceTime.now().plusDays(1));
        collaboration.repeatMeeting(me,"collab",poll.getId(),2);
        collaboration.repeatMeeting(me,"collab",poll.getId(),2);
        assertThat(meetings.list(me,"collab",0)).hasSize(3);
        assertThat(meetings.get(me,"collab",poll.getId()).repeatable()).isFalse();
        TaskEdit edit = new TaskEdit("읽기",other.getId(),ServiceTime.today().minusDays(1),poll.getId(),java.util.UUID.randomUUID());
        community.create(me,"collab",edit);
        community.create(me,"collab",edit);
        List<RoomCollaboration.Task> tasks = community.detail(other,"collab").tasks();
        assertThat(tasks).hasSize(1);
        RoomCollaboration.Task task = tasks.get(0);
        assertThat(task.meetingId()).isEqualTo(poll.getId());
        assertThat(review.waiting()).singleElement().satisfies(w->assertThat(w.kind()).isEqualTo("TASK"));
        work.startTask(other,25,"TASK",task.id());
        assertThat(work.targets(other)).singleElement().satisfies(target->assertThat(target.room()).isEqualTo("collab"));
        assertThat(work.week(other,0)).isEmpty();
        work.cancel(other);
        community.edit(me,task.id(),new TaskChange("새 할 일",me.getId(),ServiceTime.today(),"DOING",task.revision()));
        em.flush();em.clear();
        RoomCollaboration.Task updated = community.detail(me,"collab").tasks().get(0);
        assertThat(updated.state()).isEqualTo("DOING");
        assertThat(updated.revision()).isGreaterThan(task.revision());
        community.delegate(me,"collab",new CommunityActions.Delegation("DEPUTY",other.getId()));
        var deputy = community.detail(other, "collab");
        assertThat(deputy.host()).isTrue();
        assertThat(deputy.canDelegate()).isFalse();
        community.delegate(me,"collab",new CommunityActions.Delegation("HOST",other.getId()));
        var host = community.detail(other, "collab");
        assertThat(host.deputyId()).isNull();
        assertThat(host.canDelegate()).isTrue();
        assertThatThrownBy(()->community.edit(me,task.id(),new TaskChange("old",me.getId(),null,"DONE",task.revision())))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test void roomAccessAndAssignedTasks() {
        ChatRoom chat = groupRoom("team", me);
        em.persist(ChatMessage.builder().id("test").room(chat).member(me).type(MessageType.TALK).message("모여요").build());
        em.flush();em.clear();
        community.notice(me,"team",new CommunityActions.Note("공지"));
        community.pin(me,"test",true);
        community.bookmark(me,"test",new CommunityActions.Note("연구"));
        assertThat(community.saved(me,"연구",0)).singleElement().satisfies(m->assertThat(m.text()).isEqualTo("모여요"));
        assertThat(community.saved(other,"",0)).isEmpty();
        community.forget(me,"test");
        assertThat(community.saved(me,"",0)).isEmpty();
        community.create(me,"team",new TaskEdit("읽기",other.getId(),ServiceTime.today()));
        assertThat(community.rooms(me)).hasSize(1);
        RoomCollaboration.Details details = community.detail(other,"team");
        assertThat(details.pins()).hasSize(1);
        assertThat(details.host()).isFalse();
        assertThat(details.announcement()).isEqualTo("공지");
        RoomCollaboration.Task task = details.tasks().get(0);
        assertThat(task.editable()).isTrue();
        assertThat(task.removable()).isFalse();
        assertThat(work.discover(other, "")).anyMatch(s -> s.title().equals("내 그룹 할 일"));
        assertThat(work.discover(me, "")).noneMatch(s -> s.title().equals("내 그룹 할 일"));
        community.update(other,task.id(),true);
        assertThat(work.relative(other,0).getBody().fields().entries()).anyMatch(e->e.kind().equals("그룹 완료"));
        assertThat(work.discover(other, "")).noneMatch(s -> s.title().equals("내 그룹 할 일"));
        assertThatThrownBy(() -> community.remove(other, task.id())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->community.detail(user("outside",3),"team")).isInstanceOf(ResponseStatusException.class);
    }

    @Test void sharedResourcesAlsoIncludeWebAddressesWithoutAScheme() {
        ChatRoom chat = ChatRoom.builder().roomId("links").name("자료").count(1L).build();
        em.persist(chat);
        em.persist(ChatRoomMember.builder().member(me).room(chat).build());
        em.persist(ChatMessage.builder().id("link").room(chat).member(me).type(MessageType.TALK)
                .message("자료 WWW.example.test/guide").build());
        em.persist(ChatMessage.builder().id("plain").room(chat).member(me).type(MessageType.TALK)
                .message("일반 대화").build());
        assertThat(community.resources(me, "links", 0)).extracting(RoomAccess.Resource::id).containsExactly("link");
    }

    @Test void reactionsRespectTargetAndViewerAndHideWithPinnedMessages() {
        Board board = Board.builder().member(me).content("글").build();
        em.persist(board);
        String key = board.getId().toString();
        when(boardSearch.findById(board.getId())).thenReturn(board);
        when(visibility.canViewBoard(board, me)).thenReturn(true);
        ChatRoom chat = groupRoom("shared", null);
        ChatMessage message = ChatMessage.builder().id(key).room(chat).member(me)
                .type(MessageType.TALK).message("공유 https://example.test/item.pdf").build();
        em.persist(message);

        community.pin(me, key, true);
        community.react(me, "board", key, "👏");
        community.react(me, "chat", key, "👍");
        assertThat(community.react(other, "chat", key, "👍").getBody().fields().counts()).containsOnly(entry("👍", 2L));
        Reactions changed = community.react(other, "chat", key, "😂").getBody().fields();
        assertThat(changed.mine()).isEqualTo("😂");
        assertThat(changed.counts()).containsOnly(entry("👍", 1L), entry("😂", 1L));
        assertThat(community.reactions(me, "chat", key, "👏").getBody().fields().mine()).isEqualTo("👍");
        assertThat(community.react(me, "chat", key, "").getBody().fields().mine()).isNull();
        assertThat(community.reactions(me, "board", key, null).getBody().fields().counts()).containsOnly(entry("👏", 1L));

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

    @Test void onlyUnansweredMembersArePromptedOnceBeforeTheFinalReminder() {
        LocalDateTime now = ServiceTime.now();
        ChatPoll poll = meeting(groupRoom("rsvp", null), now.plusDays(2));
        meetings.reply(other, "rsvp", poll.getId(), "YES");
        em.flush();
        collaboration.requestReplies(poll.getId());
        verifyNoInteractions(alerts);
        try (MockedStatic<ServiceTime> time = mockStatic(ServiceTime.class)) {
            time.when(ServiceTime::now).thenReturn(now.plusHours(25));
            collaboration.requestReplies(poll.getId());
            collaboration.requestReplies(poll.getId());
        }
        verify(alerts).createUngrouped(eq(me), anyString(), eq(spring.study.notification.entity.Group.MEETING), eq("rsvp"));
        verifyNoMoreInteractions(alerts);
        assertThat(poll.getResponseDueAt()).isNull();
        assertThat(poll.getMeetingRemindedAt()).isNull();
    }

    @Test void meetingRepliesAndNotesStayInTheRoom() {
        ChatPoll poll = meeting(groupRoom("plan", null), ServiceTime.now().plusMinutes(15));
        meetings.reply(other, "plan", poll.getId(), "YES");
        meetings.reply(other, "plan", poll.getId(), "NO");
        collaboration.editMeeting(other, "plan", poll.getId(), 0L, "물 준비", null);
        Meetings.Card card = meetings.list(me, "plan", 0).get(0);
        assertThat(card.replies()).singleElement().satisfies(r -> assertThat(r.answer()).isEqualTo("NO"));
        assertThat(card.notes()).isEqualTo("물 준비");
        collaboration.remindMeeting(poll.getId());
        collaboration.remindMeeting(poll.getId());
        verify(alerts, times(1)).createUngrouped(eq(me), anyString(), any(), eq("plan"));
        verifyNoMoreInteractions(alerts);
        assertThatThrownBy(() -> collaboration.editMeeting(me, "plan", poll.getId(), 0L, "덮어쓰기", null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test void onlyTheOwnerMayGrantEdit() {
        Memo memo = Memo.builder().title("비공개").content("원본").color(MemoColor.AMBER).owner(me).build();
        em.persist(memo);
        long id=memo.getId();
        notes.share(me,id,new SharedNotes.Share(other.getEmail(),"EDIT"));
        notes.folder(other,id,new SharedNotes.Folder("연구"));
        assertThat(notes.notes(other).get(0).folder()).isEqualTo("연구");
        assertThat(notes.notes(me).get(0).folder()).isNull();
        MemoContentRequestDto data = new MemoContentRequestDto("변경","변경",0L,null);
        when(drafts.find(id)).thenReturn(java.util.Optional.of(MemoDraft.persisted(new MemoResponseDto(memo), me.getId())));
        when(drafts.withLock(eq(id), any())).thenAnswer(call ->
                call.<java.util.function.Function<String, ?>>getArgument(1).apply("lock"));
        assertThat(memos.openShared(other, id).getBody().fields()).isInstanceOf(MemoResponseDto.class);
        MemoSaveStatusDto saved = memos.saveShared(other, id, data).getBody().fields();
        assertThat(saved.version()).isEqualTo(1);
        verify(drafts).store(argThat(draft -> draft.memo().content().equals("변경")), eq("lock"));
        assertThat(notes.history(me,id)).singleElement().satisfies(e -> {
            assertThat(e.content()).isEqualTo("원본");
            assertThat(e.afterContent()).isEqualTo("변경");
            assertThat(e.editor()).isEqualTo("other");
        });
        assertThatThrownBy(()->notes.history(other,id)).isInstanceOf(ResponseStatusException.class);
        clearInvocations(drafts);
        notes.share(me,id,new SharedNotes.Share(other.getEmail(),"READ"));
        assertThatThrownBy(()->memos.saveShared(other,id,data)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(drafts, database);
    }

    @Test void cinemaControlAndVoting() {
        when(room.onlineId(anyLong())).thenReturn("live");
        int first=video("바다"),second=video("숲");
        Cinema.State view = cinema.change(me,new Cinema.Command("select",first,0,0));
        cinema.change(me,new Cinema.Command("play",first,12,view.revision()));
        Cinema.State guest = cinema.state(other);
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
        roof.sign(other,me.getId(),null);
        roof.sign(other,me.getId(),"반가워요");
        assertThat(roof.guests(me)).singleElement().satisfies(g->assertThat(g.body()).isEqualTo("반가워요"));
        assertThat(roof.guests(other)).isEmpty();
        when(room.onlineId(me.getId())).thenReturn("active");
        workspace.startRooftop(me,25);
        assertThat(roof.common(other).participants()).singleElement().satisfies(x->assertThat(x.mine()).isFalse());
        work.cancel(me);
        assertThat(roof.common(me).participants()).isEmpty();
        roof.change(me,new RoofActions.Change("revoke",0,0,other.getEmail()));
        assertThatThrownBy(()->roof.visit(other,me.getId())).isInstanceOf(ResponseStatusException.class);
    }

    @Test void rooftopDecorationsAreSharedButOnlyTheOwnerCanMoveThemAsARegularMember() {
        RoofRecord match = new RoofRecord("first", me, ServiceTime.now(), "win", 60);
        match.match(5, true, null, "연습", BattleElement.WATER, BattleElement.FIRE);
        em.persist(match);
        assertThat(roof.profile(me).shop().get(4).owned()).isTrue();
        assertThatThrownBy(() -> roof.change(me, new RoofActions.Change("buy", 4, 0, null)))
                .isInstanceOf(ResponseStatusException.class);
        roof.place(me, new RoofActions.Place(0, 4));
        em.flush();
        em.clear();
        assertThat(roof.common(other).tiles()).startsWith("4");
        assertThatThrownBy(() -> roof.place(other, new RoofActions.Place(0, 0)))
                .isInstanceOf(ResponseStatusException.class);
        roof.place(me, new RoofActions.Place(0, 0));
        assertThat(roof.common(other).tiles()).startsWith("0");
    }

    @Test void aQuestCanOnlyBeCollectedOnceAndSpendingIsIsolated() {
        RoofRecord match = new RoofRecord("battle",me,ServiceTime.now(),"win",60);
        match.match(5,true,null,"연습",BattleElement.WATER,BattleElement.FIRE);
        em.persist(match);
        RoofActions.Profile profile = roof.profile(me);
        assertThat(profile.level()).isEqualTo(2);
        assertThat(profile.titles()).contains("첫 승의 별");
        RoofActions.Change claim = new RoofActions.Change("claim",0,0,null);
        roof.change(me,claim);
        assertThat(roof.profile(me).coins()).isEqualTo(10);
        roof.change(me,new RoofActions.Change("buy",0,0,null));
        roof.change(me,new RoofActions.Change("wear",0,0,null));
        RoofActions.Profile equipped = roof.profile(me);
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
        ops.audit(me.getId(),"PUT /api/studio/admin/flags/{name} name=club enabled=true extra=internal",200);
        em.flush();em.clear();
        assertThat(ops.list("build",20)).hasSize(1);
        assertThat(ops.list("size",20).get(0).amount()).isEqualTo(2048);
        assertThat(ops.list("flag",20)).singleElement().satisfies(f->assertThat(f.amount()).isOne());
        assertThat(ops.list("audit",20)).singleElement().satisfies(entry -> {
            assertThat(entry.actor()).isEqualTo(me.getId());
            assertThat(entry.label()).isEqualTo("PUT /api/studio/admin/flags/{name} name=club enabled=true");
        });
        var audience = ops.audience();
        assertThat(audience.mau()).isEqualTo(2);
        assertThat(audience.dau()).isEqualTo(2);
    }

    @Test void deletedPostLeavesTheDueQueueWhenPermanentlyRemoved() {
        Board board = Board.builder().member(me).content("만료").build();
        board.setPublication("TRASH");
        board.setReleaseAt(ServiceTime.now().minusDays(1));
        em.persist(board);
        long id=board.getId();
        em.flush();em.clear();
        assertThat(posts.due()).contains(id);
        assertThat(posts.list(me)).isEmpty();
        Board hidden = boards.includingArchived(me.getId()).get(0);
        boards.delete(hidden);
        em.flush();em.clear();
        assertThat(posts.due()).doesNotContain(id);
        assertThat(boards.includingArchived(me.getId())).isEmpty();
    }
}
