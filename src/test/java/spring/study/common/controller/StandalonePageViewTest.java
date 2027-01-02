package spring.study.common.controller;

import org.hibernate.collection.spi.PersistentBag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.thymeleaf.context.Context;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.templateresolver.SpringResourceTemplateResolver;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import spring.study.account.controller.AccountViewController;
import spring.study.account.dto.TransferRecipient;
import spring.study.account.facade.AccountViewFacade;
import spring.study.account.service.AccountService;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.controller.AdminViewController;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.facade.AdminViewFacade;
import spring.study.admin.service.LedgerCheck;
import spring.study.admin.service.SystemIncidentService;
import spring.study.admin.service.AccountFlowService;
import spring.study.appeal.controller.AppealViewController;
import spring.study.collection.controller.CollectionViewController;
import spring.study.collection.facade.CollectionViewFacade;
import spring.study.collection.service.CollectionService;
import spring.study.board.component.BoardDetailReader;
import spring.study.board.component.BoardPurchases;
import spring.study.board.controller.BoardPaymentController;
import spring.study.board.facade.BoardPaymentApiFacade;
import spring.study.board.facade.BoardPaymentViewFacade;
import spring.study.board.controller.BoardViewController;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.dto.BoardSearchCard;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.dto.BoardSearchHit;
import spring.study.board.dto.PurchasedBoard;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.facade.BoardBookmarkApiFacade;
import spring.study.board.facade.BoardViewFacade;
import spring.study.notification.controller.NotificationViewController;
import spring.study.notification.push.PushDelivery;
import spring.study.playground.component.RooftopJournal;
import spring.study.playground.component.RooftopRoom;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardService;
import spring.study.chat.controller.ChatViewController;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.facade.ChatViewFacade;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomService;
import spring.study.comment.controller.CommentViewController;
import spring.study.comment.service.CommentService;
import spring.study.common.component.MobileViewModelAdvice;
import spring.study.common.dto.IpLocationResponse;
import spring.study.common.dto.PageView;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.IpLocationService;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.service.VisibilityAccessPolicy.BoardScope;
import spring.study.favorite.controller.FavoriteViewController;
import spring.study.favorite.service.FavoriteService;
import spring.study.forbidden.controller.ForbiddenViewController;
import spring.study.forbidden.entity.Forbidden;
import spring.study.forbidden.entity.Risk;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.playground.controller.PlaygroundController;
import spring.study.report.controller.ReportViewController;
import spring.study.follow.controller.FollowViewController;
import spring.study.follow.service.FollowService;
import spring.study.diary.controller.DiaryViewController;
import spring.study.diary.facade.DiaryViewFacade;
import spring.study.diary.service.DiaryService;
import spring.study.member.controller.MemberViewController;
import spring.study.member.dto.MemberResponseDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.facade.MemberViewFacade;
import spring.study.member.service.MemberService;
import spring.study.memo.controller.MemoViewController;
import spring.study.todo.controller.TodoViewController;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.TodoFrequency;
import spring.study.todo.component.WeekReview;
import spring.study.todo.facade.TodoViewFacade;
import spring.study.todo.service.TodoService;

import spring.study.account.entity.AccountTransactionType;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.admin.dto.AccountFlowRow;
import spring.study.admin.dto.AccountFlowTotals;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(StandalonePageViewTest.Config.class)
@WebAppConfiguration
class StandalonePageViewTest {
    private static final ResultMatcher NO_STORE = header().string("Cache-Control", "no-store");

    @Autowired WebApplicationContext context;
    @Autowired JwtManager jwtManager;
    @Autowired BoardService boards;
    @Autowired VisibilityAccessPolicy visibility;
    @Autowired BoardBookmarkService bookmarks;
    @Autowired FavoriteService favorites;
    @Autowired CommentService comments;
    @Autowired TodoService todos;
    @Autowired DiaryService diaries;
    @Autowired SystemIncidentService incidents;
    @Autowired IpLocationService ipLocations;
    @Autowired AccountFlowService flow;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private String render(MockHttpServletRequestBuilder request, ResultMatcher... checks) throws Exception {
        String html = mvc.perform(request).andExpect(status().isOk()).andExpectAll(checks)
                .andReturn().getResponse().getContentAsString();
        assertThat(html).containsOnlyOnce("/js/core/version.js")
                .containsSubsequence("/js/core/version.js", "/js/common/web-write.js", "/js/core/client.js");
        if (html.contains("class=\"tools-side\"")) {
            assertThat(html).containsOnlyOnce("/js/common/page-tools.js")
                    .containsOnlyOnce("/css/common/page-tools.css")
                    .containsOnlyOnce("aria-controls=\"tools-drawer\"")
                    .containsOnlyOnce("id=\"tools-drawer\"");
        }
        return html;
    }

    private String render(String path) throws Exception {
        return render(get(path));
    }

    private static void writePage(String name, String html) throws IOException {
        Path output = Files.createDirectories(Path.of("build", "standalone-pages"));
        Files.writeString(output.resolve(name + ".html"), html);
    }

    private void signInAdmin() {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(1L).role(Role.ADMIN).build());
    }

    @Test
    void directPagesShowTheViewerInNavigationAndFollowTheTargetMember() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").profile("/img/viewer.png").role(Role.USER).build();
        Member author = Member.builder().id(2L).email("author@example.test").profile("/img/author.png").name("작성자").build();
        Board board = Board.builder().id(42L).member(author).content("게시글 본문\n다크모드에서도 읽을 수 있는 내용").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(boards.findOptional(42L)).thenReturn(Optional.of(board));
        when(favorites.reactions(viewer, 42L)).thenReturn(spring.study.common.dto.Reactions.EMPTY);
        when(boards.findById(42L)).thenReturn(board);
        when(boards.neighbors(42L, author, false)).thenReturn(new BoardService.Neighbors(0, 0));
        when(visibility.boardScope(author, viewer, board.getVisibility())).thenReturn(BoardScope.PUBLIC_ONLY);
        Map<String, String> routes = Map.of("board", "/board/view?id=42", "comment", "/comment?id=42",
                "favorite", "/favorites?id=42", "follower", "/follow/follower?email=author@example.test",
                "following", "/follow/following?email=author@example.test");
        for (Map.Entry<String, String> route : routes.entrySet()) {
            String html = render(get(route.getValue()).header("User-Agent", "iPhone Mobile"),
                    model().attribute("email", viewer.getEmail()), model().attribute("profile", viewer.getProfile()));
            if (route.getKey().startsWith("follow")) {
                assertThat(html).contains("data-mode=\"" + route.getKey() + "\"", "data-target-email=\"author@example.test\"");
            }
            assertThat(html).containsOnlyOnce("/js/core/client.js").containsOnlyOnce("/js/core/ui.js");
            String entry = switch (route.getKey()) {
                case "board" -> "board/view";
                case "comment" -> "comment/list";
                default -> "member/list-page";
            };
            assertThat(html).containsOnlyOnce("type=\"module\" src=\"/js/" + entry + ".mjs");
            int navigationStart = html.indexOf("<nav class=\"navi\"");
            assertThat(navigationStart).as(route.getKey()).isNotNegative();
            assertThat(html.substring(navigationStart, html.indexOf("</nav>", navigationStart)))
                    .contains(viewer.getProfile()).containsOnlyOnce("href=\"/memos\"").doesNotContain(author.getProfile());
            writePage(route.getKey(), html);
        }
    }

    @Test
    void wordRequestsKeepTheirDestinationWhenLoginIsRequired() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(null);
        mvc.perform(get("/report").param("targetType", "FORBIDDEN_WORD"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/member/login?*url=/report?targetType=FORBIDDEN_WORD"));
    }

    @Test
    void wordRequestsUseTheReportFormAndOnlyLegacyRowsRemainSelectable() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(9L).role(Role.ADMIN)
                .email("admin@example.test").profile("/img/p.png").build());
        mvc.perform(get("/forbidden/list")).andExpect(redirectedUrl("/report?targetType=FORBIDDEN_WORD"));
        assertThat(render("/report/my")).contains("href=\"/report?targetType=FORBIDDEN_WORD\"");
        String form = render(get("/report").param("targetType", "FORBIDDEN_WORD"));
        assertThat(form).contains("id=\"word\"", "maxlength=\"100\"", "id=\"reason\"")
                .doesNotContain("id=\"targetIdDisplay\"", "id=\"risk\"");
        String ordinary = render(get("/report").param("targetType", "BOARD").param("targetId", "42"));
        assertThat(ordinary).contains("id=\"targetIdDisplay\"", "data-value=\"42\"").doesNotContain("id=\"word\"");
        for (String page : List.of(form, ordinary)) {
            assertThat(page).containsOnlyOnce("class=\"support-links tools-links\"")
                    .containsSubsequence("class=\"tools-heading\"", "id=\"reportForm\"", "<aside class=\"tools-side\"",
                            "href=\"/report/my\" aria-current=\"page\"", "</aside>");
        }
        writePage("support-word", form);
        writePage("support-form", ordinary);

        when(context.getBean(ForbiddenService.class).findAll()).thenReturn(List.of(
                Forbidden.builder().id(1L).word("이전신청").risk(Risk.HIGH).status(Status.PROPOSAL).build(),
                Forbidden.builder().id(2L).word("승인단어").risk(Risk.LOW).status(Status.APPROVAL).build()));
        assertThat(render("/admin/forbidden/word/list")).contains("이전신청", "승인단어", "href=\"/admin/report\"")
                .containsOnlyOnce("admin-forbidden-checkbox");
    }

    @Test
    void personalRecordsKeepTheMemoExitGuardAndPrivateDiary() throws Exception {
        Member viewer = Member.builder().id(17L).email("records@example.test").role(Role.USER).profile("/img/user.png").build();
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String memo = mvc.perform(get("/memos").flashAttr("member", viewer))
                .andExpect(status().isOk())
                .andExpect(model().attribute("email", viewer.getEmail()))
                .andExpect(model().attribute("profile", viewer.getProfile()))
                .andExpect(model().attribute("draftOwnerId", viewer.getId()))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(memo).containsOnlyOnce("class=\"navi\"").containsOnlyOnce("id=\"records-menu\"")
                .containsOnlyOnce("/js/common/theme.js").containsOnlyOnce("/js/common/common.js")
                .contains("aria-current=\"page\">메모", "id=\"memo-app\"", "id=\"navMoreLinks\"", viewer.getProfile(),
                        "id=\"notification-nav-icon\"", "/js/common/call-alerts.js")
                .doesNotContain("data-title-only")
                .containsPattern("href=\"/diary/list\"[^>]*data-memo-navigation")
                .containsPattern("href=\"/todo/week\"[^>]*data-memo-navigation")
                .containsPattern("href=\"/studio\\?review=1#month\"[^>]*data-memo-navigation");
        assertThat(memo).containsOnlyOnce("id=\"record-tabs\"")
                .containsOnlyOnce("class=\"record-links\"")
                .containsSubsequence("id=\"records-menu\"", "id=\"record-tabs\"", "</dialog>", "class=\"memo-topbar\"", "class=\"record-open\"");
        writePage("memo", memo);
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(diaries.findPage(viewer, null, 0, DiaryService.LIST_PAGE_SIZE)).thenReturn(Page.empty());
        String diary = mvc.perform(get("/diary/list"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(diary).containsOnlyOnce("id=\"records-menu\"")
                .containsSubsequence("id=\"record-tabs\"", "<main")
                .contains("aria-current=\"page\">일기", "나만 볼 수 있는 일기", "href=\"/diary/write\"", "월간 회고")
                .doesNotContain("id=\"visibility\"");
        writePage("diary", diary);
    }

    @Test
    void standaloneMemberPagesLoadOnlyTheTitleFeed() {
        SpringTemplateEngine engine = context.getBean(SpringTemplateEngine.class);
        Context model = new Context();
        for (String view : List.of("member/devices", "playground/rooftop")) {
            assertThat(engine.process(view, model)).as(view)
                    .containsSubsequence("/js/common/read.js", "/js/common/common.js", "data-title-only")
                    .containsOnlyOnce("/js/common/common.js")
                    .doesNotContain("/js/common/call-alerts.js");
        }
    }

    @Test
    void accessLayoutKeepsPasswordVerificationAndItsAssetsOnThePasswordPage() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        String password = render(get("/member/updatePassword").header("User-Agent", "Mobile"));
        assertThat(password).contains("access-page mobile-view", "data-verification-required=\"true\"")
                .containsSubsequence("/css/member/update-password.css", "access-header", "id=\"verificationCode\"", "/js/member/updatePassword.js")
                .containsOnlyOnce("/js/common/web-write.js");
        assertThat(render("/member/find")).contains("<h1>아이디·비밀번호 찾기</h1>", "/member/findByEmail")
                .doesNotContain("update-password.css", "verificationCode", "updatePassword.js");
    }

    @Test
    void rooftopKeepsVoiceControlsAccessibleOutsideTheClubMenu() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(7L).role(Role.USER).build());
        String html = render("/playground");
        assertThat(html).containsSubsequence("class=\"roof-voice\"", "class=\"chat-panel\"", "<aside class=\"tools-side\"",
                "id=\"growth-open\"", "id=\"wardrobe-open\"", "id=\"roof-extra\"", "</aside>");
        writePage("rooftop", html);
    }

    @Test
    void workspaceHasOneCalendarAndOneNotificationFeedInBothLayouts() throws Exception {
        Member viewer = Member.builder().id(7L).email("viewer@example.test").profile("/img/viewer.png").role(Role.USER).build();
        String html = render(get("/studio").flashAttr("member", viewer));
        String review = render(get("/studio").param("review", "1").header("User-Agent", "Android").flashAttr("member", viewer));
        assertThat(html).contains("id=\"month-records\" hidden").containsOnlyOnce("id=\"notification-banner\"");
        assertThat(review).contains("<body class=\"mobile-view\">").containsOnlyOnce("id=\"record-tabs\"")
                .containsSubsequence("id=\"records-menu\"", "aria-current=\"page\">월간 회고", "</dialog>",
                        "id=\"month-records\"", "href=\"/studio#month\"", "class=\"record-open\"", "id=\"studio-nav\"")
                .doesNotContain("id=\"month-records\" hidden");
        writePage("studio", html);
        writePage("month", review);
        assertThat(html).contains("href=\"#month\"", "href=\"/todo\"", "href=\"#rooms\"", "href=\"#folders\"")
                .containsOnlyOnce("/js/common/calendar.js").containsOnlyOnce("/js/common/common.js")
                .doesNotContain("data-title-only", "href=\"#ops\"", "mobile-view");
        String embedded = render(get("/studio").flashAttr("member", viewer).param("embedded", "1").header("User-Agent", "Android"));
        writePage("studio-embedded", embedded);
        for (String page : List.of(html, embedded)) {
            assertThat(page).containsOnlyOnce("/js/core/client.js").containsOnlyOnce("/js/common/theme.js")
                    .contains("href=\"#quiet\"", "href=\"#muted\"", "id=\"studio-nav\"")
                    .containsSubsequence("/js/core/ui.js", "/js/studio/kit.js", "/js/studio/work.mjs");
        }
        assertThat(embedded).contains("data-title-only", "id=\"studio-nav\"").doesNotContain("mobile-view")
                .containsOnlyOnce("/js/common/common.js").doesNotContain("id=\"notification-nav-icon\"", "id=\"month-records\"");
    }

    @Test
    void workspaceTabsKeepTheirHeaderAndViewerActions() throws Exception {
        for (Role role : List.of(Role.USER, Role.ADMIN)) {
            Member viewer = Member.builder().id(7L).email("viewer@example.test").profile("/img/viewer.png").role(role).build();
            when(jwtManager.getLoginMember()).thenReturn(viewer);
            for (String path : List.of("/todo", "/collection")) {
                String html = render(path);
                assertThat(html).containsOnlyOnce("/js/common/theme.js").containsOnlyOnce("id=\"studio-nav\"")
                        .contains("<h1>내 작업실</h1>", "href=\"/studio#quiet\"", "href=\"/studio#muted\"", viewer.getProfile(),
                                "aria-current=\"page\">" + (path.equals("/todo") ? "할 일" : "보관함"));
                assertThat(html.contains("data-admin-console")).isEqualTo(role == Role.ADMIN);
                if (role == Role.USER) writePage(path.substring(1), html);
            }
        }
    }

    @Test
    void accountLayoutLoadsPageScriptsAfterTheirDependencies() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        assertThat(render("/account")).containsSubsequence("data-owner=\"1\"", "/js/common/format.js",
                "/js/account/format.js", "/js/account/moves.js", "/js/account/cards.js", "/js/account/page.js", "/js/common/common.js");
        assertThat(render(get("/account/transactions").param("account", "100")))
                .containsSubsequence("data-account=\"100\"", "/js/account/format.js", "/js/account/transactions.mjs")
                .containsOnlyOnce("id=\"notification-banner\"").doesNotContain("/js/account/page.js");
    }

    @Test
    void transferSelectorRendersTheDestinationsWithoutTheRecipientsBalance() throws Exception {
        Member viewer = Member.builder().id(1L).email("sender@example.test").role(Role.USER).build();
        Member recipient = Member.builder().id(2L).email("recipient@example.test").name("받는 사람").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(context.getBean(MemberService.class).findMember(recipient.getEmail())).thenReturn(recipient);
        when(context.getBean(AccountService.class).transferRecipients(recipient)).thenReturn(List.of(
                new TransferRecipient("100", "생활비", "입출금"), new TransferRecipient("101", "여행", "적금")));

        String html = render(get("/account/transfer").param("email", recipient.getEmail()));
        assertThat(html).contains("생활비", "여행", "입출금", "적금", "value=\"100\"", "value=\"101\"")
                .doesNotContain("account-page-amount");
    }

    @Test
    void profileGalleryKeepsViewerAndAuthorSeparate() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").profile("/viewer.png").role(Role.USER).build();
        Member author = Member.builder().id(2L).email("author@example.test").profile("/author.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(context.getBean(MemberService.class).findById(2L)).thenReturn(author);
        when(visibility.boardScope(author, viewer, author.getVisibility())).thenReturn(BoardScope.PUBLIC_ONLY);
        when(boards.countByMember(author, false)).thenReturn(3L);
        when(context.getBean(AccountService.class).hasTransferRecipient(author)).thenReturn(true);
        String own = render(get("/member/detail").param("email", viewer.getEmail()));
        assertThat(own).contains("id=\"studio-profile-card\"", "gallery-empty").doesNotContain("data-owner=", "id=\"follow\"");
        String gallery = render(get("/member/search/detail").param("id", "2"),
                model().attribute("email", viewer.getEmail()), model().attribute("member", author),
                model().attribute("board_count", 3L));
        assertThat(gallery).contains("data-owner=\"2\"", "id=\"follow\"", "id=\"memberTransferBtn\"").doesNotContain("gallery-empty");
        assertThat(gallery).containsOnlyOnce("id=\"profile-post-template\"")
                .contains("id=\"modalEditVisibility\"", "/js/member/profile.mjs", "/js/member/member-detail.mjs",
                        "data-follow-list=\"follower\"", "data-follow-list=\"following\"");
        for (String modal : List.of("followerModal", "followingModal", "favoriteModal", "commentModal")) {
            assertThat(gallery).containsOnlyOnce("id=\"" + modal + "\"");
        }
    }

    @Test
    void profileCountsUseTheSameVisibilityScopeAsTheAuthorsFeed() throws Exception {
        Member viewer = Member.builder().id(7L).email("reader@example.test").role(Role.USER).build();
        Member author = Member.builder().id(9L).email("private@example.test").profile("/private.png")
                .visibility(CommonVisibility.PRIVATE).role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(context.getBean(MemberService.class).findMember(author.getEmail())).thenReturn(author);
        when(visibility.boardScope(author, viewer, author.getVisibility()))
                .thenReturn(BoardScope.DENIED, BoardScope.INCLUDING_PRIVATE);
        when(boards.countByMember(author, true)).thenReturn(4L);
        mvc.perform(get("/member/search/detail").param("email", author.getEmail()))
                .andExpect(status().isForbidden());
        String fromChat = render(get("/member/search/detail").param("email", author.getEmail()).param("source", "chat"),
                model().attribute("status", true), model().attribute("board_count", 4L));
        assertThat(fromChat).contains("id=\"chatMemberDetailBack\"");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void savedBoardOriginalRendersAfterThePersistenceSessionCloses(int imageCount) throws Exception {
        Member owner = Member.builder().id(8L).email("owner@example.test").name("작성자")
                .profile("/img/viewer.png").role(Role.USER).build();
        Board board = Board.builder().id(43L).member(owner).content("게시글 본문").build();
        List<BoardImg> images = List.of(
                BoardImg.builder().id(1L).imgSrc("/img/first-photo.webp").build(),
                BoardImg.builder().id(2L).imgSrc("/img/second-photo.webp").build());
        board.setImg(new PersistentBag<>(null, images.subList(0, imageCount)));
        board.setFavorites(new PersistentBag<>());
        board.setComment(new PersistentBag<>());
        when(jwtManager.getLoginMember()).thenReturn(owner);
        when(boards.findOptional(43L)).thenReturn(Optional.of(board));
        when(boards.findById(43L)).thenReturn(board);
        when(boards.neighbors(43L, owner, true)).thenReturn(new BoardService.Neighbors(0, 0));
        when(visibility.boardScope(owner, owner, board.getVisibility())).thenReturn(BoardScope.INCLUDING_PRIVATE);
        when(favorites.reactions(owner, 43L)).thenReturn(new spring.study.common.dto.Reactions(Map.of("👍", 3L), "👍"));
        when(comments.countComments(board)).thenReturn(7L);
        when(bookmarks.contains(owner, 43L)).thenReturn(true);

        String html = render(get("/board/view").param("id", "43"));
        assertThat(html).contains("data-saved=\"true\"", "id=\"like_cnt43\">3<", "id=\"comment_cnt43\">7<",
                "data-likes=\"43\"", "data-comments=\"43\"");
        assertThat(html).containsSubsequence("id=\"complete\"", "<aside class=\"tools-side\"", "id=\"edit\"",
                "id=\"addPhotos\"", "id=\"editVisibility\"", "id=\"delete\"", "</aside>");
        if (imageCount == 0) {
            writePage("board-owner", html);
            assertThat(html).doesNotContain("id=\"board-images\"", "id=\"main_img43\"", "src=\"/img/IMG_0111.jpeg\"");
        } else {
            assertThat(html).contains("id=\"main_img43\"", "src=\"/img/first-photo.webp\"")
                    .containsPattern("id=\"board-images\"[^>]*>\\s*\\[\\{");
        }
        if (imageCount == 2) {
            assertThat(html).contains("id=\"left43\"", "id=\"right43\"", "id=\"imageCounter43\">1 / 2", "second-photo.webp");
        } else {
            assertThat(html).doesNotContain("id=\"imageCounter43\"", "second-photo.webp");
        }
    }

    @Test
    void paidPostHtmlOnlyIncludesTheIntroBeforePurchase() throws Exception {
        Member viewer = Member.builder().id(11L).email("buyer@example.test").profile("/img/viewer.png").role(Role.USER).build();
        Member author = Member.builder().id(12L).email("seller@example.test").profile("/img/author.png").name("작성자").build();
        author.receiveSupportIn("91988888");
        Board post = Board.builder().id(91L).member(author).content("구매자에게만 보이는 본문").build();
        post.setPrice(1250);
        post.setPreview("오늘의 여행 기록");
        post.setPayoutAccount("91999999");
        post.setImg(List.of(BoardImg.builder().id(33L).imgSrc("private/paid-board/image.jpg").build()));
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(boards.findOptional(91L)).thenReturn(Optional.of(post));
        when(favorites.reactions(viewer, 91L)).thenReturn(spring.study.common.dto.Reactions.EMPTY);
        when(boards.neighbors(91L, author, false)).thenReturn(new BoardService.Neighbors(0, 0));
        when(visibility.boardScope(author, viewer, post.getVisibility())).thenReturn(BoardScope.PUBLIC_ONLY);
        when(visibility.isLocked(post, viewer)).thenReturn(true, false);
        String locked = render("/board/view?id=91");
        assertThat(locked).contains("오늘의 여행 기록", "1,250원", "id=\"boardCheckout\"")
                .doesNotContain(post.getContent(), "private/paid-board/", "91999999", "91988888", "main_img91", "id=\"editContent\"", "id=\"tools-drawer\"", "/account/payments?support=");
        String unlocked = render("/board/view?id=91");
        assertThat(unlocked).contains("구매 완료").doesNotContain("판매 중");
        assertThat(unlocked).contains(post.getContent(), "/api/boardImg/paid/91/33", "/account/payments?support=12")
                .doesNotContain("private/paid-board/", "91999999", "91988888", "id=\"boardCheckout\"");
        for (String page : List.of(locked, unlocked)) {
            assertThat(page).containsOnlyOnce("data-board-bookmark=\"91\"");
        }
        writePage("checkout", locked);
        String payments = render("/account/payments");
        assertThat(payments).containsSubsequence("id=\"paymentContent\"", "<aside class=\"tools-side\"",
                "tab=received", "tab=sent", "tab=splits", "tab=settings", "href=\"/account\"", "</aside>");
        writePage("payments", payments);
        writePage("paid-write", render("/board/write"));
        when(context.getBean(BoardPurchases.class).list(viewer, 0)).thenReturn(new PageImpl<>(List.of(new PurchasedBoard(91L, "작성자", "오늘의 여행 기록",
                1250, LocalDateTime.of(2026, 12, 21, 10, 10)))));
        assertThat(render(get("/board/purchases"), NO_STORE))
                .contains("오늘의 여행 기록", "1,250원", "2026.12.21", "/board/view?id=91");
    }

    @Test
    void standaloneSearchAcceptsLegacyFeedLinks() throws Exception {
        Member viewer = Member.builder().id(7L).email("viewer@example.test").profile("/img/viewer.png").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        String home = render("/board/main");
        writePage("home", home);
        assertThat(home).containsPattern("<dialog\\b(?![^>]*\\sopen\\b)[^>]*id=\"records-menu\"")
                .containsOnlyOnce("id=\"feed-posts\"")
                .containsOnlyOnce("id=\"board-gallery-template\"")
                .contains("data-previous", "data-next", "data-sale", "data-purchase", "class=\"post-tools\"")
                .containsSubsequence("/js/core/client.js", "id=\"feed-post-template\"", "/js/board/main.mjs")
                .containsSubsequence("id=\"feed-posts\"", "<aside class=\"tools-side\"", "role=\"tablist\"",
                        "id=\"personal-hub\"", "id=\"feed-activity\"", "id=\"feed-discover\"", "</aside>")
                .contains("aria-controls=\"feed-panel-activity\"", "aria-labelledby=\"feed-tab-activity\"",
                        "data-range=\"MONTH\" aria-pressed=\"true\"", "data-range=\"HOUR\" aria-pressed=\"true\"")
                .contains("/js/board/feed-tools.js")
                .contains("action=\"/search\"", "name=\"query\"", "href=\"/search\"", "href=\"/studio#folders\"")
                .containsPattern("<details\\b(?![^>]*\\sopen\\b)[^>]*id=\"personal-hub\"");

        mvc.perform(get("/board/main").param("query", "C++ & Java").param("savedOnly", "true"))
                .andExpect(redirectedUrl("/search?query=C%2B%2B+%26+Java&scope=SAVED"));

        BoardSearchHit hit = new BoardSearchHit(42L, "작성자", "C++ & Java 댓글");
        SliceImpl<BoardSearchHit> matches = new SliceImpl<>(List.of(hit), PageRequest.of(0, 10), true);
        when(boards.searchCards(viewer, "C++ & Java", true, null, 0))
                .thenReturn(List.of(new BoardSearchCard(BoardSearchGroup.COMMENT, matches)));
        String search = render(get("/board/search").param("query", "C++ & Java").param("savedOnly", "true")
                .header("User-Agent", "iPhone Mobile"), model().attribute("email", viewer.getEmail()));
        assertThat(search).contains("value=\"C++ &amp; Java\"", "data-scope=\"SAVED\"", "mobile-view",
                "href=\"/board/view?id=42\"", "group=COMMENT&amp;page=1");
    }

    @Test
    void unifiedSearchSupportsAllScopesAndLegacyProfileLinks() throws Exception {
        Member viewer = Member.builder().id(14L).email("search@example.test").profile("/img/viewer.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        for (String scope : List.of("ALL", "MEMBER", "BOARD", "SAVED", "DIARY", "CHAT", "MEMO", "TODO", "VIDEO")) {
            String page = render(get("/search").param("scope", scope).param("query", "C++ & Java"),
                    NO_STORE, model().attribute("scope", scope));
            assertThat(page).as(scope).containsOnlyOnce("id=\"search-form\"").contains("value=\"C++ &amp; Java\"");
            assertThat(page).containsSubsequence("id=\"search-query\"", "<aside class=\"tools-side\"", "data-scope=\"MEMBER\"");
            assertThat(page.contains("id=\"search-memory\"")).isEqualTo(scope.equals("ALL") || scope.equals("BOARD"));
            if (scope.equals("ALL")) writePage("search", page);
            if (scope.equals("MEMBER")) {
                assertThat(page).containsOnlyOnce("id=\"member-search-more\"").contains("maxlength=\"255\"");
                writePage("member-search", page);
            } else {
                assertThat(page).doesNotContain("id=\"member-search-more\"");
            }
        }
        mvc.perform(get("/member/search").param("name", "별명")).andExpect(view().name("search/index"))
                .andExpect(model().attribute("scope", "MEMBER")).andExpect(model().attribute("query", "별명"));
        mvc.perform(get("/search").param("query", "a".repeat(121)))
                .andExpect(model().attributeExists("searchMessage"));
    }

    @Test
    void boardSearchRemembersFiltersAfterLogin() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(null);
        mvc.perform(get("/board/search?query=coffee&savedOnly=true"))
                .andExpect(redirectedUrl("/member/login?url=%2Fboard%2Fsearch%3Fquery%3Dcoffee%26savedOnly%3Dtrue"));
    }

    @Test
    void bookmarksWeekAndDraftsUseCurrentViewer() throws Exception {
        Member viewer = Member.builder().id(7L).email("weekly@example.test").profile("/img/viewer.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        LocalDateTime today = LocalDateTime.now();
        when(todos.findCompletedForWeek(eq(viewer), any(), any())).thenReturn(new PageImpl<>(List.of(
                new TodoResponseDto(1L, "이번 주 완료", true, today, today, null),
                new TodoResponseDto(2L, "일요일 독서", true, today, today, today.toLocalDate(),
                        null, 4L, TodoFrequency.WEEKLY, true, null),
                new TodoResponseDto(3L, "자료 준비", true, today, today, today.toLocalDate(),
                        null, null, null, false, today.toLocalDate().minusDays(2)))));
        when(diaries.findForWeek(eq(viewer), any(), any())).thenReturn(Page.empty());

        mvc.perform(get("/board/bookmarks").param("page", "2"))
                .andExpect(redirectedUrl("/studio#folders"));
        assertThat(render("/todo")).contains("value=\"WEEKLY\"", "value=\"RANGE\"", "id=\"todoEndDate\"",
                "href=\"#personal\"", "href=\"#group\"", "href=\"#focus\"");
        String week = render(get("/todo/week"), NO_STORE);
        assertThat(week).containsSubsequence("id=\"record-tabs\"", "aria-current=\"page\">주간 회고", "<main")
                .contains("이번 주 완료", "매주 반복", today.toLocalDate().minusDays(2) + " ~ " + today.toLocalDate());
        writePage("week", week);
        assertThat(render("/board/write")).contains("data-draft-key=\"board:7\"");
        String write = render("/diary/write");
        assertThat(write).containsSubsequence("id=\"record-tabs\"", "aria-current=\"page\">일기", "<main", "data-draft-key=\"diary:7:new\"")
                .doesNotContain("id=\"visibility\"");
        writePage("diary-write", write);
    }

    @Test
    void onlyVerifiedGuestsSeeAppealFields() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(null);
        String guestHtml = render(get("/appeal").param("email", "guest@example.test"));
        assertThat(guestHtml).contains("id=\"appealVerificationSend\"", "guest@example.test")
                .contains("/js/appeal/form.mjs").doesNotContain("class=\"navi\"", "support-links", "/js/appeal/history.mjs")
                .containsPattern("id=\"appealHistorySection\"[^>]*\\bhidden\\b")
                .containsPattern("<fieldset id=\"appealFields\"[^>]*\\bhidden[^>]*\\bdisabled[^>]*>");

        Member viewer = Member.builder().id(7L).email("viewer@example.test").profile("/img/viewer.png").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        String html = render(get("/appeal").param("email", "guest@example.test").header("User-Agent", "Android"));
        assertThat(html).contains("id=\"appealHistory\"", "id=\"sanctionSection\"", "/js/appeal/history.mjs", "mobile-view")
                .doesNotContain("id=\"appealForm\"", "id=\"appealVerificationSend\"", "guest@example.test", "/js/appeal/form.mjs");
        for (String path : List.of("/report/my", "/appeal")) {
            String page = path.equals("/appeal") ? html : render(path);
            assertThat(page).containsOnlyOnce("class=\"navi\"").containsOnlyOnce("class=\"support-links tools-links\"")
                    .containsOnlyOnce("/js/common/theme.js").containsOnlyOnce("/js/common/common.js")
                    .contains(viewer.getProfile(), "class=\"container tools-page report-page\"", "class=\"tools-heading\"",
                            "id=\"notification-banner\"", "class=\"study-footer\"", "/css/report/form.css",
                            "href=\"" + path + "\" aria-current=\"page\"");
            writePage(path.equals("/appeal") ? "support-appeals" : "support-reports", page);
        }
    }

    @Test
    void adminModerationPagesShareSideNavigationAndMobileLayout() throws Exception {
        signInAdmin();
        for (String path : List.of("/admin/report", "/admin/report/process", "/admin/report/history", "/admin/appeal")) {
            String page = render(get(path).header("User-Agent", "Android"));
            assertThat(page).containsOnlyOnce("aria-label=\"신고·상소 관리\"")
                    .containsSubsequence("<aside class=\"tools-side\"", "aria-label=\"신고·상소 관리\"", "</aside>")
                    .containsOnlyOnce("id=\"notification-banner\"").containsOnlyOnce("/js/common/common.js")
                    .contains("mobile-view", "class=\"container admin-report-page\"", "href=\"/admin/report/bugs\"",
                            "href=\"" + path + "\" aria-current=\"page\"", "class=\"admin-bottom-nav\"");
            writePage(path.substring(1).replace('/', '-'), page);
        }
    }

    private static void assertAdminNavigation(String html, String current) {
        if (!current.equals("/admin/administrator")) {
            assertThat(html).containsSubsequence("class=\"page-back-nav\"", "id=\"admin-tools\"", "class=\"admin-tab-heading\"", "<h1");
        }
        assertThat(html).containsOnlyOnce("id=\"admin-tools\"")
                .containsSubsequence("id=\"admin-tools\"", "aria-label=\"관리자 화면\"", "href=\"/admin/operations\"",
                        "href=\"/admin/service-review\"", "href=\"/admin/redis\"", "id=\"tools-drawer\"", "class=\"admin-bottom-nav\"")
                .doesNotContain("data-auto-open")
                .doesNotContain("data-admin-directory", "/js/admin/console.js");
        String nav = html.substring(html.indexOf("class=\"admin-bottom-nav\""));
        assertThat(nav.substring(0, nav.indexOf("</nav>")))
                .containsSubsequence(">대시보드</a>", ">계좌 거래</a>", ">장애 로그</a>", ">활성 로그인</a>")
                .containsOnlyOnce("aria-current=\"page\"")
                .contains("href=\"" + current + "\" aria-current=\"page\"")
                .doesNotContain("관리 메뉴", "/admin/menu");
    }

    @Test
    void accountFlowMasksNumbersAndKeepsPageFilters() throws Exception {
        signInAdmin();
        LocalDate date = LocalDate.of(2026, 12, 10);
        AccountFlowRow row = new AccountFlowRow(7L, date.atStartOfDay(), AccountTransactionType.TRANSFER,
                AccountTransactionStatus.COMPLETED, "9191234", "9195678", 1000, 0);
        AccountFlowService.Report report = new AccountFlowService.Report(date.minusDays(29), date,
                new PageImpl<>(List.of(row), PageRequest.of(1, 30), 61),
                new AccountFlowTotals(BigDecimal.valueOf(1000), BigDecimal.ZERO, BigDecimal.ZERO));
        when(flow.report(30, AccountTransactionType.TRANSFER, 1)).thenReturn(report);
        String html = render(get("/admin/account/transactions").param("days", "30")
                .param("type", "TRANSFER").param("page", "1").header("User-Agent", "iPhone Mobile"), NO_STORE);
        assertAdminNavigation(html, "/admin/account/transactions");
        writePage("admin-accounts", html);
        assertThat(html).contains("1,000원", "이체 · 완료", "•••• 1234", "•••• 5678",
                        "days=30&amp;type=TRANSFER&amp;page=2")
                .doesNotContain("9191234", "9195678");
    }

    @Test
    void redisDashboardLinksToRedisEvents() throws Exception {
        signInAdmin();
        String redis = render(get("/admin/redis").header("User-Agent", "iPhone Mobile"), NO_STORE);
        assertThat(redis)
                .contains("class=\"event-log-heading\"", "id=\"redis-status\"", "/admin/event-logs?broker=REDIS", "id=\"redis-memo\"", "id=\"redis-service\"")
                .containsPattern("<input[^>]+id=\"redis-auto\"[^>]+checked");
        writePage("admin-redis", redis);
    }

    @Test
    void operationsControlsKeepThePageSpecificFiltersAndRefreshDefaults() throws Exception {
        signInAdmin();
        String logs = render(get("/admin/event-logs"), NO_STORE);
        assertThat(logs).containsOnlyOnce("class=\"event-log-heading\"")
                .containsSubsequence("id=\"event-operation\"", "value=\"CONSUME\"", "id=\"event-outcome\"", "value=\"NO_SUBSCRIBERS\"")
                .containsPattern("<input[^>]+id=\"event-auto\"(?![^>]*checked)[^>]*>")
                .containsOnlyOnce("id=\"event-refresh\"");
        String kafka = render(get("/admin/kafka"), NO_STORE);
        assertThat(kafka).containsOnlyOnce("class=\"event-log-heading\"")
                .containsSubsequence("<aside class=\"tools-side\"", "id=\"kafka-tab-overview\"", "id=\"kafka-tab-failures\"", "</aside>", "id=\"kafka-current\"")
                .contains("id=\"kafka-topic-search\"", "id=\"kafka-consumer-search\"", "id=\"kafka-filter\"", "value=\"REPLAY_FAILED\"")
                .containsPattern("<input[^>]+id=\"kafka-auto-refresh\"[^>]+checked")
                .containsOnlyOnce("id=\"kafka-refresh\"");
        for (String page : List.of(logs, kafka)) {
            assertThat(page).containsSubsequence("<aside class=\"tools-side\"", "aria-label=\"이벤트 운영 바로가기\"", "</aside>");
        }
        writePage("admin-logs", logs);
        writePage("admin-kafka", kafka);
    }

    @Test
    void adminConsoleOnlyStartsTheSelectedView() throws Exception {
        signInAdmin();
        String menu = render(get("/admin/menu"), model().attribute("toolsOpen", true));
        writePage("admin-menu", menu);
        assertThat(menu).containsPattern("<div[^>]*id=\"admin-tools\"[^>]*data-auto-open=\"true\"")
                .contains("/admin/operations", "/admin/service-review", "/admin/report/bugs", "/admin/ip-blocks",
                        "/admin/recommendation", "/admin/kafka", "/admin/redis")
                .doesNotContain("/js/admin/operations.mjs", "/admin/github");
        String operations = render(get("/admin/operations").param("trace", "sample"), NO_STORE);
        writePage("admin-operations", operations);
        assertThat(operations)
                .containsSubsequence("/js/core/client.js", "/js/core/ui.js", "/js/studio/kit.js", "/js/admin/operations.mjs")
                .contains("id=\"admin-operations\"", "href=\"#traces\"",
                        "href=\"#audits\"", "href=\"#review\"", "href=\"#usage\"", "/css/admin/operations.css")
                .doesNotContain("/js/admin/system-status.js", "id=\"system-status\"");
        String review = render(get("/admin/service-review"), NO_STORE, model().attributeExists("pushRows", "days", "audit"));
        writePage("admin-review", review);
        assertThat(review).doesNotContain("/js/admin/operations.mjs", "/js/admin/system-status.js");
    }

    @Test
    void onlySessionsTabLoadsLoginHistory() throws Exception {
        signInAdmin();
        String dashboard = render("/admin/administrator");
        assertAdminNavigation(dashboard, "/admin/administrator");
        assertThat(dashboard).contains("href=\"/admin/login-sessions\"", "id=\"system-status\"", "id=\"recent-report-list\"", "href=\"/admin/redis\"")
                .contains("id=\"dashboard-actions\"", "id=\"dashboard-refresh\"", "id=\"recent-incident-list\"", "href=\"/admin/operations#usage\"")
                .doesNotContain("id=\"user-status\"", "id=\"new-user\"", "id=\"new-board\"", "id=\"active-chat-room\"")
                .contains("id=\"system-tab-cpu\"", "id=\"system-tab-memory\"", "id=\"system-tab-disk\"",
                        "id=\"system-tab-heap\"", "id=\"system-tab-redis\"", "id=\"system-pause\"", "id=\"system-graph\"")
                .doesNotContain("id=\"system-incident-list\"", "id=\"token-session-list\"", "/js/admin/login-sessions.js");
        writePage("admin-performance", dashboard);
        String sessions = render(get("/admin/login-sessions"), NO_STORE);
        assertAdminNavigation(sessions, "/admin/login-sessions");
        writePage("admin-sessions", sessions);
        assertThat(sessions).containsOnlyOnce("id=\"token-session-refresh\"")
                .contains("id=\"token-session-list\"", "/js/admin/login-sessions.js")
                .doesNotContain("/js/admin/main.js", "/js/admin/system-status.js");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void incidentHistoryShowsCachedLocationsAndOnlyOffersLookupsForUncachedAddresses(boolean externalLookup) throws Exception {
        SystemIncident cached = incident(11L, "192.0.2.10");
        SystemIncident uncached = incident(12L, "192.0.2.11");
        SystemIncident unknown = incident(13L, "UNKNOWN");
        when(ipLocations.incidentLookupEnabled()).thenReturn(externalLookup);
        when(incidents.findHistory(0, null)).thenReturn(new PageImpl<>(List.of(cached, uncached, unknown),
                PageRequest.of(0, 30), 3_000));
        when(ipLocations.cachedLocations(Set.of("192.0.2.10", "192.0.2.11", "UNKNOWN"))).thenReturn(Map.of(
                "192.0.2.10", new IpLocationResponse("대한민국", null, null, "대한민국", true, "KR"),
                "UNKNOWN", IpLocationResponse.unknown()));

        String html = render(get("/admin/system/incidents"), NO_STORE);
        assertAdminNavigation(html, "/admin/system/incidents");
        assertThat(html).containsOnlyOnce("data-acknowledge=\"all\"");
        if (externalLookup) writePage("admin-incidents", html);
        assertThat(html).contains("기록 3000건", "· 대한민국", "· 지역 확인 불가", "1 / 100 페이지",
                        "IP 192.0.2.10", "IP 192.0.2.11")
                .doesNotContain("data-request-ip", "IP 192.0.2.*");
        if (externalLookup) {
            assertThat(html).contains("data-incident-id=\"12\"")
                    .containsPattern("data-request-group=\"[0-9]+\"")
                    .containsOnlyOnce(">지역 조회</button>")
                    .doesNotContain("data-incident-id=\"11\"", "data-incident-id=\"13\"", "외부 지역 조회 꺼짐");
        } else {
            assertThat(html).containsOnlyOnce("외부 지역 조회 꺼짐")
                    .doesNotContain("data-incident-id", "data-request-group", ">지역 조회</button>");
        }
    }

    @Test
    void singleIncidentShowsFullIpv6AndRequestsLocationById() throws Exception {
        SystemIncident incident = incident(14L, "2001:db8::14");
        when(incidents.findOne(14L)).thenReturn(new PageImpl<>(List.of(incident)));
        when(ipLocations.incidentLookupEnabled()).thenReturn(true);
        when(ipLocations.cachedLocations(Set.of(incident.getRequestIp()))).thenReturn(Map.of());

        String html = render(get("/admin/system/incidents").param("id", "14"), NO_STORE);
        assertThat(html).contains("IP 2001:db8::14", "data-incident-id=\"14\"", ">지역 조회</button>")
                .doesNotContain("data-request-ip");
    }

    private static SystemIncident incident(long id, String ip) {
        SystemIncident incident = SystemIncident.builder().httpStatus(500).occurredAt(LocalDateTime.of(2026, 12, 6, 9, 0))
                .requestMethod("GET").requestPath("/test").requestIp(ip).exceptionType("HTTP").errorMessage("Error").build();
        ReflectionTestUtils.setField(incident, "id", id);
        return incident;
    }

    @Test
    void dashboardPendingLinkKeepsTheFilterWhenBrowsingIncidents() throws Exception {
        when(incidents.pendingHistory(0)).thenReturn(new PageImpl<>(List.of(incident(1L, null)), PageRequest.of(0, 30), 31));
        String html = render(get("/admin/system/incidents").param("status", "pending"), NO_STORE);
        assertThat(html).contains("미확인 기록 31건", "전체 미확인 31건",
                "href=\"/admin/system/incidents?status=pending\" aria-current=\"page\">미확인</a>",
                "/admin/system/incidents?status=pending&amp;page=1");
    }

    @Test
    void historyLinksKeepStatusFilter() throws Exception {
        SystemIncident incident = SystemIncident.builder().httpStatus(503).occurredAt(LocalDateTime.of(2026, 12, 6, 9, 0))
                .requestMethod("GET").requestPath("/test").exceptionType("HTTP").errorMessage("Unavailable").build();
        when(incidents.findHistory(1, HttpStatus.Series.SERVER_ERROR))
                .thenReturn(new PageImpl<>(List.of(incident), PageRequest.of(1, 30), 61));

        String html = render(get("/admin/system/incidents").param("status", "5xx").param("page", "1"), NO_STORE);
        assertThat(html).contains("5xx 기록 61건", ">503</span>", "IP 미기록",
                "href=\"/admin/system/incidents?status=5xx\" aria-current=\"page\">5xx</a>",
                "/admin/system/incidents?status=5xx&amp;page=0", "/admin/system/incidents?status=5xx&amp;page=1",
                "/admin/system/incidents?status=5xx&amp;page=2")
                .doesNotContain(">지역 조회</button>", "외부 지역 조회 꺼짐");
    }

    @Test
    void adminListsPreservePageAndSizeWhenNavigating() throws Exception {
        Member admin = Member.builder().id(4L).email("admin@example.test").name("관리자").role(Role.ADMIN).build();
        when(jwtManager.getLoginMember()).thenReturn(admin);
        PageRequest page = PageRequest.of(1, 2);
        Board board = Board.builder().id(9L).member(admin).content("내용").build();
        when(boards.findAll(1, 2)).thenReturn(new PageView<>(List.of(new BoardResponseDto(board)), page, 3, 2));
        when(context.getBean(MemberService.class).findAll(1, 2))
                .thenReturn(new PageView<>(List.of(new MemberResponseDto(admin)), page, 3, 2));

        for (String path : List.of("/board/all", "/admin/memberCheck")) {
            String html = render(get(path).param("page", "1").param("size", "2"));
            assertThat(html).contains("admin", path + "?page=0&amp;size=2", path + "?page=1&amp;size=2")
                    .containsSubsequence("class=\"page-back-nav\"", "simple-page-title", "class=\"table-responsive\"")
                    .doesNotContain("page=0&amp;page=");
            writePage(path.equals("/board/all") ? "admin-boards" : "admin-members", html);
        }
        when(context.getBean(MemberService.class).findMember(admin.getEmail())).thenReturn(admin);
        String member = render(get("/admin/member/detail").param("email", admin.getEmail()));
        assertThat(member)
                .containsSubsequence("href=\"/admin/memberCheck\"", "simple-page-title", "id=\"email\"", "id=\"change\"", "id=\"delete\"");
        writePage("admin-member-detail", member);
    }

    @Test
    void chatRoomRendersOnlyMyAliasInTheHeaderAndEscapesIt() throws Exception {
        Member viewer = Member.builder().id(1L).email("me@example.test").name("나").role(Role.USER).build();
        Member peer = Member.builder().id(2L).email("peer@example.test").name("친구").role(Role.USER).build();
        ChatRoom room = ChatRoom.builder().id(1L).roomId("names").name("공통 제목").count(2L).build();
        ChatRoomMember mine = new ChatRoomMember(viewer, room);
        mine.setTitleAlias("<내 모임>");
        ChatRoomMember theirs = new ChatRoomMember(peer, room);
        theirs.setTitleAlias("친구의 별명");
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(context.getBean(ChatRoomService.class).find("names")).thenReturn(room);
        ChatRoomMemberService memberships = context.getBean(ChatRoomMemberService.class);
        when(memberships.exist(viewer, room)).thenReturn(true);
        when(memberships.find(room)).thenReturn(List.of(theirs, mine));
        String html = render(get("/chat/chatRoom").param("roomId", "names"));
        writePage("chat-room", html);
        assertThat(html).contains("id=\"chat-room-title\">&lt;내 모임&gt;", "id=\"chat-room-size\">2명",
                "id=\"chat-details-alias-form\"", "id=\"chat-details-title-form\"")
                .containsSubsequence("id=\"chat-room-notice\"", "id=\"chat-details-panel\"", "id=\"audio-call-start\"",
                        "id=\"video-call-start\"", "id=\"chat-organize\"", "id=\"room-studio\"")
                .doesNotContain("친구의 별명", "<내 모임>");
    }

    @Test
    void chatListShowsFourProfilesAtMostAndOnlyPositiveUnreadCounts() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").profile("/viewer.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        List<Member> peers = java.util.stream.IntStream.rangeClosed(1, 5)
                .mapToObj(i -> Member.builder().name("친구" + i).profile("/peer-" + i + ".png").build()).toList();
        List<ChatRoomRow> rows = java.util.stream.IntStream.rangeClosed(0, 5)
                .mapToObj(i -> new ChatRoomRow(ChatRoom.builder().id(i + 1L).roomId("sample-" + i)
                        .name(i == 0 ? "혼자 만든 방" : "모임 " + i).build(),
                        peers.subList(0, i), i == 1 ? 0 : i * 25L)).toList();
        rows.get(0).room().setLastMessage("숨긴 마지막 메시지");
        rows.get(1).room().setLastMessage("공개된 미리보기");
        when(context.getBean(ChatMessageService.class).hiddenPreviews(viewer)).thenReturn(java.util.Set.of(1L));
        when(context.getBean(ChatRoomMemberService.class).directory(viewer)).thenReturn(rows);
        String html = render("/chat/chatList");
        writePage("chat-list", html);
        assertThat(html).contains("친구1 친구2 친구3 친구4", "id=\"room-filter\"", ">99+</span>",
                        "href=\"/chat/chatRoom?roomId=sample-1\"", "href=\"/chat/chatRoom?roomId=sample-5\"")
                .containsSubsequence("id=\"room-filter\"", "data-room-code=", "<aside class=\"tools-side\"",
                        "id=\"create-chat-room\"", "id=\"chat-devices\"", "id=\"call-history\"", "id=\"room-archive\"", "</aside>")
                .doesNotContain("id=\"admin-call-end\"")
                .contains("sample-0", "혼자 만든 방", "공개된 미리보기", "친구5")
                .doesNotContain("숨긴 마지막 메시지", "peer-5.png", ">0</span>");
    }

    @Test
    void adminChatKeepsServerSearchAndPagingSeparateFromCallTools() throws Exception {
        signInAdmin();
        when(context.getBean(ChatRoomService.class).adminRooms("모임", 0)).thenReturn(
                new SliceImpl<>(List.of(new AdminChatRoom("meeting", "주말 모임", 3L)), PageRequest.of(0, 30), true));
        String html = render(get("/chat/chatList").param("query", "모임"));
        writePage("admin-chat-list", html);
        assertThat(html).containsSubsequence("name=\"query\"", "주말 모임", "다음</a>", "<aside class=\"tools-side\"",
                        "id=\"join-chat-room\"", "id=\"admin-call-end\"", "</aside>")
                .doesNotContain("id=\"room-filter\"", "id=\"room-archive\"");
    }

    @Test
    void notificationFiltersShareOnePanelOutsideTheInbox() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(1L).role(Role.USER).email("me@example.test").build());
        String html = render("/notification/list");
        writePage("notifications", html);
        assertThat(html).containsOnlyOnce("class=\"noti-group\"")
                .containsSubsequence("class=\"noti-ul\"", "<aside class=\"tools-side\"", "data-group=\"CHAT\"", "</aside>");
    }

    @Configuration
    @EnableWebMvc
    @Import({PlaygroundController.class, SearchViewController.class, BoardPaymentController.class, BoardPaymentViewFacade.class, ChatViewController.class, ChatViewFacade.class, BoardViewController.class, BoardViewFacade.class, BoardDetailReader.class, BoardBookmarkApiFacade.class, CommentViewController.class,
            FavoriteViewController.class, FollowViewController.class, NotificationViewController.class, MobileViewModelAdvice.class,
            MemberViewController.class, MemberViewFacade.class, AccountViewController.class, AccountViewFacade.class,
            TodoViewController.class, TodoViewFacade.class, WeekReview.class, DiaryViewController.class, DiaryViewFacade.class, MemoViewController.class, AppealViewController.class,
            ReportViewController.class, ForbiddenViewController.class, CollectionViewController.class, CollectionViewFacade.class,
            AdminViewController.class, AdminViewFacade.class, DeploymentMetadata.class})
    static class Config {
        @Bean spring.study.admin.controller.ServiceReviewController serviceReview(DeploymentMetadata deployment) {
            LedgerCheck ledger = mock(LedgerCheck.class);
            when(ledger.latest()).thenReturn(new spring.study.admin.dto.Audit(LocalDateTime.now(), 1, 0, List.of()));
            PushDelivery push = mock(PushDelivery.class);
            when(push.summary(any())).thenReturn(new spring.study.notification.push.PushDelivery.Summary("ANDROID", 0, 0, 0, 0, 0));
            return new spring.study.admin.controller.ServiceReviewController(new spring.study.admin.facade.ServiceReviewViewFacade(
                    new spring.study.admin.component.ServiceReview(ledger, push,
                            mock(spring.study.admin.component.ActivitySummary.class), deployment)));
        }
        @Bean spring.study.studio.StudioPage studioPage() {
            return new spring.study.studio.StudioPage(mock(spring.study.studio.ops.Maintenance.class));
        }
        @Bean ChatRoomMemberService roomMembers() { return mock(ChatRoomMemberService.class); }
        @Bean ChatMessageService chatMessages() { return mock(ChatMessageService.class); }
        @Bean ChatRoomService rooms() { return mock(ChatRoomService.class); }
        @Bean RooftopRoom rooftop() { return new RooftopRoom(mock(RooftopJournal.class)); }
        @Bean AccountFlowService accountFlow() { return mock(AccountFlowService.class); }
        @Bean AccountService accounts() { return mock(AccountService.class); }
        @Bean JwtManager jwtManager() { return mock(JwtManager.class); }
        @Bean BoardService boards() { return mock(BoardService.class); }
        @Bean BoardPurchases purchases() { return mock(BoardPurchases.class); }
        @Bean spring.study.payment.PaymentController paymentPage(JwtManager jwt) {
            return new spring.study.payment.PaymentController(jwt, mock(spring.study.payment.SupportApiFacade.class),
                    mock(spring.study.payment.SplitBillApiFacade.class), mock(spring.study.common.facade.ModerationFacade.class));
        }
        @Bean BoardPaymentApiFacade paymentFacade() { return mock(BoardPaymentApiFacade.class); }
        @Bean BoardBookmarkService bookmarks() { return mock(BoardBookmarkService.class); }
        @Bean TodoService todos() { return mock(TodoService.class); }
        @Bean DiaryService diaries() { return mock(DiaryService.class); }
        @Bean FavoriteService favorites() { return mock(FavoriteService.class); }
        @Bean CommentService comments() { return mock(CommentService.class); }
        @Bean FollowService follows() { return mock(FollowService.class); }
        @Bean VisibilityAccessPolicy visibility() { return mock(VisibilityAccessPolicy.class); }
        @Bean MemberService memberService() { return mock(MemberService.class); }
        @Bean CollectionService collectionService() { return mock(CollectionService.class); }
        @Bean ForbiddenService forbiddenService() { return mock(ForbiddenService.class); }
        @Bean SystemIncidentService incidents() { return mock(SystemIncidentService.class); }
        @Bean IpLocationService ipLocations() { return mock(IpLocationService.class); }

        @Bean SpringTemplateEngine templateEngine(ApplicationContext context) {
            SpringResourceTemplateResolver resolver = new SpringResourceTemplateResolver();
            resolver.setApplicationContext(context);
            resolver.setPrefix("classpath:/templates/");
            resolver.setSuffix(".html");
            resolver.setCharacterEncoding("UTF-8");
            SpringTemplateEngine engine = new SpringTemplateEngine();
            engine.setTemplateResolver(resolver);
            engine.addDialect(new SpringSecurityDialect());
            return engine;
        }

        @Bean ThymeleafViewResolver viewResolver(SpringTemplateEngine engine) {
            ThymeleafViewResolver resolver = new ThymeleafViewResolver();
            resolver.setTemplateEngine(engine);
            resolver.setCharacterEncoding("UTF-8");
            return resolver;
        }
    }
}
