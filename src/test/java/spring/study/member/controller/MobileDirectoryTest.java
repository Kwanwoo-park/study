package spring.study.member.controller;

import java.time.LocalDateTime;
import spring.study.account.controller.AccountApiController;
import spring.study.account.dto.AccountResponseDto;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountType;
import spring.study.account.facade.AccountApiFacade;
import spring.study.account.service.AccountService;
import spring.study.chat.controller.ChatApiController;
import spring.study.chat.dto.ChatSearchResult;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.facade.ChatApiFacade;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatMessageService;
import org.hamcrest.Matcher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import spring.study.board.dto.BoardSearchCard;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.dto.BoardSearchHit;
import spring.study.board.service.BoardService;
import spring.study.member.facade.MemberApiFacade;
import spring.study.member.facade.MobileReadApiFacade;
import spring.study.member.service.MemberService;
import spring.study.member.service.UserService;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.follow.service.FollowService;
import spring.study.playground.component.RooftopRoom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.admin.controller.AdminApiController;
import spring.study.admin.facade.AdminApiFacade;
import spring.study.admin.facade.AdminDashboardApiFacade;
import spring.study.chat.controller.ChatViewController;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.facade.ChatViewFacade;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;
import spring.study.jwt.controller.MobileAuthController;
import spring.study.jwt.facade.MobileAuthApiFacade;
import spring.study.member.dto.MemberSearchResponseDto;
import spring.study.member.dto.MobileCapabilities;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.List;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class MobileDirectoryTest {
    private final Member viewer = Member.builder().id(1L).email("member@example.test").name("회원").role(Role.USER).build();
    @Spy private JwtManager auth;
    @Mock private AccountService accounts;
    @InjectMocks private AccountApiFacade accountApiFacade;
    @Mock private ChatRoomService rooms;
    @Mock private ChatRoomMemberService membership;
    @Mock private ChatMessageService messages;
    @InjectMocks private ChatApiFacade chat;
    @Mock private FollowService follows;
    @Mock private MemberService members;
    @Mock private UserService users;
    @InjectMocks private MemberApiFacade memberApiFacade;
    @Mock private VisibilityAccessPolicy visibility;
    @Mock private BoardService boards;
    @Mock private RooftopRoom rooftop;
    @InjectMocks private MobileReadApiFacade reads;
    @Mock private AdminDashboardApiFacade dashboard;
    @InjectMocks private AdminApiFacade admin;
    @InjectMocks private ChatViewFacade chatPage;
    @InjectMocks private MobileAuthApiFacade mobileAuth;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        CommonApiFacade common = new CommonApiFacade();
        mvc = MockMvcBuilders.standaloneSetup(
                new AccountApiController(auth, accountApiFacade),
                new AdminApiController(auth, common, admin, null, null, null, null, null, null, dashboard),
                new ChatApiController(auth, common, chat, null, null, null, null),
                new ChatViewController(chatPage), new MobileAuthController(mobileAuth, auth),
                new MemberApiController(auth, common, memberApiFacade, null),
                new MobileReadController(auth, null, null, reads))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void memberSearchReturnsOnlyFieldsUsedBySearchClients() throws Exception {
        when(auth.getLoginMember()).thenReturn(viewer);
        when(members.findMembersByName(viewer, "소연", null)).thenReturn(new SliceImpl<>(List.of(
                new MemberSearchResponseDto(9L, "소연", "/img/friend.png")), PageRequest.of(0, 20), true));
        when(members.findMembersByName(viewer, "소연", 9L)).thenReturn(new SliceImpl<>(List.of(
                new MemberSearchResponseDto(4L, "소연", "/img/friend.png"))));

        mvc.perform(get("/api/member/search").param("name", "소연"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"result":10,"nextBeforeId":9,"list":[
                          {"id":9,"name":"소연","profile":"/img/friend.png"}
                        ]}
                        """, JsonCompareMode.STRICT));
        mvc.perform(get("/api/member/search").param("name", "소연").param("beforeId", "9"))
                .andExpect(status().isOk())
                .andExpect(MobileContractTest.example("/api/member/search"));
    }

    @Test
    void accountRecoveryReturnsOnlyTheEmailNeededForVerification() throws Exception {
        when(users.replacePhoneNumber("01000000000")).thenReturn("normalized");
        when(members.findMember("normalized", "2000-01-01")).thenReturn(Member.builder()
                .id(37L).email("recover@example.test").name("private").phone("01000000000").birth("2000-01-01").build());
        mvc.perform(get("/api/member/find/info").param("birth", "2000-01-01").param("phone", "01000000000"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"result":10,"member":{"email":"recover@example.test"}}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void phoneChangesAreBoundToTheAuthenticatedMember() throws Exception {
        String body = """
                {"email":"owner@example.test","phone":"01000000000","birth":"2000-01-01"}
                """;
        String path = "/api/member/updatePhone";
        mvc.perform(patch(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(Member.builder().id(3L).email("owner@example.test").role(Role.USER).build());
        mvc.perform(patch(path).contentType("application/json").content(body.replace("owner@", "other@")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(members);
        mvc.perform(patch(path).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(3));
        verify(members).updatePhoneAndBirth(3L, "01000000000", "2000-01-01");
    }

    @Test
    void notificationLinksCannotRejoinButExplicitInvitationsStillCan() throws Exception {
        ChatRoom room = ChatRoom.builder().roomId("group").name("모임").count(1L).build();
        when(auth.getLoginMember()).thenReturn(viewer);
        when(rooms.find("group")).thenReturn(room);
        for (String parameter : List.of("joinedOnly", "messageId", "callId")) {
            mvc.perform(get("/chat/chatRoom").param("roomId", "group").param(parameter, "true"))
                    .andExpect(redirectedUrl("/chat/chatList?unavailable=true"));
        }
        mvc.perform(get("/chat/chatRoom").param("roomId", "group"))
                .andExpect(model().attribute("flag", true));
        when(membership.exist(viewer, room)).thenReturn(true);
        mvc.perform(get("/chat/chatRoom").param("roomId", "group").param("joinedOnly", "true"))
                .andExpect(model().attribute("flag", false));
    }

    @Test
    void accountListIncludesTypeCodesAndDisplayNames() throws Exception {
        when(auth.getLoginMember()).thenReturn(viewer);
        List<AccountType> types = List.of(AccountType.DEPOSIT_WITHDRAWAL,
                AccountType.INSTALLMENT_SAVINGS, AccountType.TIME_DEPOSIT);
        when(accounts.findByMember(viewer)).thenReturn(types.stream()
                .map(type -> Account.builder().accountType(type).member(viewer).build())
                .map(AccountResponseDto::new).toList());

        mvc.perform(get("/api/account/list")).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(10))
                .andExpect(jsonPath("$.list[*].accountType", contains("DEPOSIT_WITHDRAWAL", "INSTALLMENT_SAVINGS", "TIME_DEPOSIT")))
                .andExpect(jsonPath("$.list[*].accountTypeName", contains("입출금", "적금", "예금")));
    }

    @Test
    void groupRoomCanBeCreatedWithoutAnExplicitTitle() throws Exception {
        ChatRoom room = ChatRoom.builder().id(42L).roomId("auto").name("").count(1L).build();
        when(auth.getLoginMember()).thenReturn(viewer);
        when(rooms.createRoom("", 1L)).thenReturn(room);
        mvc.perform(post("/api/chat/createRoom")).andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value("auto"));
        verify(membership).save(viewer, room);
    }

    @Test
    void createGroupRoomReturnsPublicRoomIdAlongsideNumericResult() throws Exception {
        ChatRoom room = ChatRoom.builder().id(17L).roomId("4acd2014-cd5c-4212-b691-c1cb083ae558").name("모임").count(1L).build();
        when(auth.getLoginMember()).thenReturn(viewer);
        when(rooms.createRoom("모임", 1L)).thenReturn(room);

        mvc.perform(post("/api/chat/createRoom").param("name", "모임")).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(17))
                .andExpect(jsonPath("$.roomId").value(room.getRoomId()));
        verify(membership).save(viewer, room);
    }

    @Test
    void guestAndMemberRejectionsPreserveTheLogoutPolicyOfEachAdminRoute() throws Exception {
        String online = "/api/admin/member/online";
        mvc.perform(get(online)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("유효하지 않은 세션"));
        mvc.perform(get("/api/admin/chat/rooms")).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(viewer);
        mvc.perform(get("/api/admin/system/processes")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("잘못된 접근입니다"));
        mvc.perform(get("/api/admin/chat/rooms")).andExpect(status().isForbidden());
        verifyNoInteractions(rooms);
        verify(auth, never()).logout();

        mvc.perform(get(online)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("잘못된 접근입니다"));
        verify(auth).logout();
    }

    @Test
    void dashboardRequiresAdminAndServesOnlyTheSummary() throws Exception {
        String path = "/api/admin/dashboard";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(viewer);
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        verifyNoInteractions(dashboard);

        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.ADMIN).build());
        when(dashboard.dashboard()).thenReturn(ApiResponses.object(
                new AdminDashboardApiFacade.Snapshot(0, 0, 3L, 1, List.of(), List.of())));
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"result":10,"unacknowledged":0,"pendingReports":0,"loginLocks":3,"failedJobs":1,
                         "reports":[],"incidents":[]}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void adminDirectoryAndWebViewUseTheSameRows() throws Exception {
        String path = "/api/admin/chat/rooms";
        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.ADMIN).build());
        List<AdminChatRoom> list = List.of(new AdminChatRoom("new", "최근 방", 3L), new AdminChatRoom("old", "이전 방", 2L));
        when(rooms.adminRooms()).thenReturn(list);
        when(rooms.adminRooms("", 0)).thenReturn(new SliceImpl<>(list, PageRequest.of(0, 30), true));
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"result":10,"rooms":[{"roomId":"new","name":"최근 방","participantCount":3},
                                  {"roomId":"old","name":"이전 방","participantCount":2}]}
                        """, JsonCompareMode.STRICT));
        mvc.perform(get("/chat/chatList")).andExpect(view().name("chat/adminChatList"))
                .andExpect(model().attribute("roomList", list));
        mvc.perform(get(path).param("page", "0")).andExpect(status().isOk())
                .andExpect(MobileContractTest.example(path));
    }

    @Test
    void chatSearchPreservesTheArrayAndAdvertisesTheNextPage() throws Exception {
        ChatRoom room = ChatRoom.builder().roomId("joined").name("공부").count(1L).build();
        when(auth.getLoginMember()).thenReturn(viewer);
        when(rooms.find("joined")).thenReturn(room);
        when(membership.exist(viewer, room)).thenReturn(true);
        ChatSearchResult hit = new ChatSearchResult("m1", "검색", LocalDateTime.of(2026, 12, 10, 12, 0));
        when(messages.search(room, viewer, "검색", null, null, 0))
                .thenReturn(new SliceImpl<>(List.of(hit), PageRequest.of(0, 50), true));
        String path = "/api/chat/messages/search";
        mvc.perform(get(path).param("roomId", "joined").param("query", "검색"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next", "true"))
                .andExpect(MobileContractTest.example(path));
    }

    @Test
    void mobileStatsRequireLoginAndRespectProfileVisibility() throws Exception {
        String profile = "/api/mobile/profile";
        String rooftopPath = "/api/mobile/rooftop/count";
        for (String path : List.of(profile, rooftopPath, "/api/mobile/board/matches")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        Member hidden = Member.builder().email("hidden@example.test").build();
        when(auth.getLoginMember()).thenReturn(viewer);
        when(members.findMemberOrNull("unknown@example.test")).thenReturn(null);
        when(members.findMemberOrNull(hidden.getEmail())).thenReturn(hidden);
        mvc.perform(get(profile).param("email", "unknown@example.test")).andExpect(status().isForbidden());
        mvc.perform(get(profile).param("email", hidden.getEmail())).andExpect(status().isForbidden());
        verify(visibility).canViewMember(hidden, viewer);
        verifyNoInteractions(follows);
        when(follows.countFollowers(viewer)).thenReturn(12L);
        when(follows.countFollowing(viewer)).thenReturn(4L);
        mvc.perform(get(profile)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(MobileContractTest.example(profile));
        when(rooftop.size()).thenReturn(7);
        mvc.perform(get(rooftopPath)).andExpect(status().isOk()).andExpect(MobileContractTest.example(rooftopPath));
    }

    @Test
    void mobileProfileShowsSupportOnlyForEligibleMembersWithoutExposingTheirAccount() throws Exception {
        Member author = Member.builder().id(7L).email("author@example.test").role(Role.USER).build();
        author.receiveSupportIn("12345");
        when(auth.getLoginMember()).thenReturn(viewer);
        when(members.findMemberOrNull(author.getEmail())).thenReturn(author);
        when(visibility.canViewMember(author, viewer)).thenReturn(true);

        mvc.perform(get("/api/mobile/profile").param("email", author.getEmail()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.acceptsSupport").value(true))
                .andExpect(jsonPath("$.supportAccount").doesNotExist());

        author.ban();
        mvc.perform(get("/api/mobile/profile").param("email", author.getEmail()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.acceptsSupport").value(false));
    }

    @Test
    void boardMatchesKeepTheGroupAndPageAndRejectInvalidQueries() throws Exception {
        String path = "/api/mobile/board/matches";
        when(auth.getLoginMember()).thenReturn(viewer);
        mvc.perform(get(path)).andExpect(status().isBadRequest());
        mvc.perform(get(path).param("query", "x".repeat(256))).andExpect(status().isBadRequest());
        mvc.perform(get(path).param("query", "a").param("page", "-1")).andExpect(status().isBadRequest());
        verifyNoInteractions(boards);
        SliceImpl<BoardSearchHit> hits = new SliceImpl<>(List.of(new BoardSearchHit(42L, "회원", "검색")), PageRequest.of(1, 10), true);
        BoardSearchGroup group = BoardSearchGroup.REPLY;
        when(boards.searchCards(viewer, "검색", true, group, 1)).thenReturn(List.of(new BoardSearchCard(group, hits)));
        mvc.perform(get(path).param("query", " 검색 ").param("savedOnly", "true").param("group", "REPLY").param("page", "1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(MobileContractTest.example(path));
    }

    @Test
    void featureListIsPublicCacheableAndAvailableAlongsideTheSignedInMember() throws Exception {
        Matcher<Iterable<? extends String>> features = contains(MobileCapabilities.CURRENT.features().toArray(String[]::new));
        mvc.perform(get("/api/mobile/capabilities")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=300")))
                .andExpect(jsonPath("$.features").value(features)).andExpect(jsonPath("$.email").doesNotExist());
        mvc.perform(get("/api/mobile/auth/me")).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(viewer);
        mvc.perform(get("/api/mobile/auth/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(viewer.getEmail()))
                .andExpect(jsonPath("$.features").value(features));
    }
}
