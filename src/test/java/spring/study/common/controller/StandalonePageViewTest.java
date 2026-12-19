package spring.study.common.controller;

import org.hibernate.collection.spi.PersistentBag;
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
import org.springframework.http.HttpStatus;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.thymeleaf.context.Context;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.templateresolver.SpringResourceTemplateResolver;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.controller.AdminViewController;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.facade.AdminViewFacade;
import spring.study.admin.service.SystemIncidentService;
import spring.study.admin.service.AccountFlowService;
import spring.study.appeal.controller.AppealViewController;
import spring.study.board.controller.BoardViewController;
import spring.study.board.dto.BoardBookmarkDto;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.dto.BoardSearchCard;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.dto.BoardSearchHit;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.facade.BoardBookmarkFacade;
import spring.study.board.facade.BoardViewFacade;
import spring.study.common.component.DailyQuotes;
import spring.study.playground.component.RooftopJournal;
import spring.study.playground.component.RooftopRoom;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardService;
import spring.study.chat.controller.ChatViewController;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.facade.ChatPageFacade;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.comment.controller.CommentViewController;
import spring.study.comment.service.CommentService;
import spring.study.common.component.MobileViewModelAdvice;
import spring.study.common.dto.PageView;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.controller.FavoriteViewController;
import spring.study.favorite.service.FavoriteService;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.follow.controller.FollowViewController;
import spring.study.follow.service.FollowService;
import spring.study.diary.controller.DiaryViewController;
import spring.study.diary.facade.DiaryFacade;
import spring.study.diary.service.DiaryService;
import spring.study.member.dto.MemberResponseDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.todo.controller.TodoViewController;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.TodoFrequency;
import spring.study.todo.facade.WeekReviewFacade;
import spring.study.todo.service.TodoService;

import spring.study.account.entity.AccountTransactionType;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.admin.dto.AccountFlowRow;
import spring.study.admin.dto.AccountFlowTotals;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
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
    @Autowired AccountFlowService flow;

    @Test
    void directPagesRenderViewerNavThemeAndContent() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").profile("/img/viewer.png").role(Role.USER).build();
        Member author = Member.builder().id(2L).email("author@example.test").profile("/img/author.png").name("작성자").build();
        Board board = Board.builder().id(42L).member(author).content("게시글 본문\n다크모드에서도 읽을 수 있는 내용").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(boards.existBoard(42L)).thenReturn(true);
        when(boards.findById(42L)).thenReturn(board);
        when(boards.getBoardIdList(42L, author, false)).thenReturn(new long[]{0, 0});
        when(visibility.canViewBoard(board, viewer, false)).thenReturn(true);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        Path output = Path.of("build", "standalone-pages");
        Files.createDirectories(output);

        Map<String, String> routes = Map.of("board", "/board/view?id=42", "comment", "/comment?id=42",
                "favorite", "/favorites?id=42", "follower", "/follow/follower?email=author@example.test",
                "following", "/follow/following?email=author@example.test");
        for (Map.Entry<String, String> route : routes.entrySet()) {
            MvcResult result = mvc.perform(get(route.getValue()).header("User-Agent", "iPhone Mobile"))
                    .andExpect(status().isOk())
                    .andExpect(model().attribute("email", viewer.getEmail()))
                    .andExpect(model().attribute("profile", viewer.getProfile()))
                    .andExpect(content().string(containsString("class=\"navi\"")))
                    .andExpect(content().string(containsString("/js/common/theme.js")))
                    .andExpect(content().string(containsString("/js/common/common.js")))
                    .andReturn();
            String html = result.getResponse().getContentAsString();
            int navigationStart = html.indexOf("<nav class=\"navi\">");
            assertThat(html).containsOnlyOnce("/js/common/theme.js")
                    .containsOnlyOnce("/css/lib/bootstrap.min.css")
                    .containsOnlyOnce("/css/common/common.css")
                    .containsSubsequence("/css/lib/bootstrap.min.css", "/css/common/common.css");
            if (route.getKey().startsWith("follow")) {
                assertThat(html).contains("data-mode=\"" + route.getKey() + "\"", "data-target-email=\"author@example.test\"")
                        .containsOnlyOnce("/js/member/list.js")
                        .containsSubsequence("/js/common/format.js", "/js/member/list.js", "/js/follow/follow.js");
            }
            assertThat(html.substring(navigationStart, html.indexOf("</nav>", navigationStart)))
                    .contains(viewer.getProfile(), "profile-icon", "data-theme=\"system\"").doesNotContain(author.getProfile());
            Files.writeString(output.resolve(route.getKey() + ".html"), html);
        }
    }

    @Test
    void profileGallerySharesTheListScriptsAndKeepsSeparateModalControls() {
        var engine = context.getBean(SpringTemplateEngine.class);
        String gallery = engine.process("fragments/board-modal", Set.of("profileGallery"), new Context());

        assertThat(gallery).containsOnlyOnce("/js/member/list.js")
                .containsSubsequence("/js/lib/jquery.min.js", "/js/lib/bootstrap.min.js",
                        "/js/member/list.js", "/js/follow/modal.js", "/js/favorite/modal.js");
        for (String type : List.of("follower", "following", "favorite")) {
            for (String suffix : List.of("", "Overlay", "Body", "Close")) {
                assertThat(gallery).containsOnlyOnce("id=\"" + type + "Modal" + suffix + "\"");
            }
        }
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
        when(boards.existBoard(43L)).thenReturn(true);
        when(boards.findById(43L)).thenReturn(board);
        when(boards.getBoardIdList(43L, owner, true)).thenReturn(new long[]{0, 0});
        when(visibility.canViewBoard(board, owner, true)).thenReturn(true);
        when(favorites.countFavorites(board)).thenReturn(3L);
        when(comments.countComments(board)).thenReturn(7L);
        when(bookmarks.contains(owner, 43L)).thenReturn(true);

        String html = MockMvcBuilders.webAppContextSetup(context).build().perform(get("/board/view").param("id", "43"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"like_cnt43\">3</label>")))
                .andExpect(content().string(containsString("id=\"comment_cnt43\">7</label>")))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("data-saved=\"true\"");
        if (imageCount == 0) {
            assertThat(html).doesNotContain("id=\"main_img43\"", "src=\"/img/IMG_0111.jpeg\"");
        } else {
            assertThat(html).contains("id=\"main_img43\"", "src=\"/img/first-photo.webp\"");
        }
        if (imageCount == 2) {
            assertThat(html).contains("id=\"left43\" onclick=\"fnLeft(43, boardImages)\"",
                    "id=\"right43\" onclick=\"fnRight(43, boardImages)\"",
                    "id=\"imageCounter43\">1 / 2", "const boardImages =", "second-photo.webp");
        } else {
            assertThat(html).doesNotContain("id=\"imageCounter43\"", "const boardImages =");
        }
    }

    @Test
    void standaloneSearchAcceptsLegacyFeedLinks() throws Exception {
        Member viewer = Member.builder().id(7L).email("viewer@example.test").profile("/img/viewer.png").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();

        MvcResult result = mvc.perform(get("/board/main")).andExpect(status().isOk()).andReturn();
        var quote = (DailyQuotes.DailyQuote) result.getModelAndView().getModel().get("quote");
        String feed = result.getResponse().getContentAsString();
        assertThat(feed).contains("href=\"/board/search\"", "href=\"/board/bookmarks\"",
                        "오늘의 명언", quote.author(), quote.url(), quote.date(), "daily-quote.js")
                .containsPattern("<details\\b(?![^>]*\\sopen\\b)[^>]*id=\"personal-hub\"")
                .doesNotContain("id=\"board-query\"");

        mvc.perform(get("/board/main").param("query", "C++ & Java").param("savedOnly", "true"))
                .andExpect(redirectedUrl("/board/search?query=C%2B%2B+%26+Java&savedOnly=true"));

        var hit = new BoardSearchHit(42L, "작성자", "C++ & Java 댓글");
        var matches = new org.springframework.data.domain.SliceImpl<>(List.of(hit), PageRequest.of(0, 10), true);
        when(boards.searchCards(viewer, "C++ & Java", true, null, 0))
                .thenReturn(List.of(new BoardSearchCard(BoardSearchGroup.COMMENT, matches)));
        String search = mvc.perform(get("/board/search").param("query", "C++ & Java").param("savedOnly", "true")
                        .header("User-Agent", "iPhone Mobile"))
                .andExpect(status().isOk()).andExpect(model().attribute("email", viewer.getEmail()))
                .andReturn().getResponse().getContentAsString();
        assertThat(search).contains("action=\"/board/search\"", "value=\"C++ &amp; Java\"", "href=\"/board/main\"",
                        "id=\"board-search-results\"", "mobile-view")
                .containsPattern("<input id=\"board-saved-only\"[^>]*checked=\"checked\"")
                .containsOnlyOnce("class=\"board-match-card\"")
                .contains(">댓글</h2>", "href=\"/board/view?id=42\"", "group=COMMENT&amp;page=1")
                .doesNotContain(">답글</h2>");
    }

    @Test
    void boardSearchRemembersFiltersAfterLogin() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(null);
        MockMvcBuilders.webAppContextSetup(context).build()
                .perform(get("/board/search?query=coffee&savedOnly=true"))
                .andExpect(redirectedUrl("/member/login?url=%2Fboard%2Fsearch%3Fquery%3Dcoffee%26savedOnly%3Dtrue"));
    }

    @Test
    void bookmarksWeekAndDraftsUseCurrentViewer() throws Exception {
        Member viewer = Member.builder().id(7L).email("weekly@example.test").profile("/img/viewer.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(bookmarks.list(viewer, 0)).thenReturn(new PageImpl<>(List.of(
                new BoardBookmarkDto(42L, "작성자", "저장한 글", "/img/first-photo.webp"),
                new BoardBookmarkDto(43L, "작성자", "사진이 없는 글", null))));
        LocalDateTime today = LocalDateTime.now();
        when(todos.findCompletedForWeek(eq(viewer), any(), any())).thenReturn(new PageImpl<>(List.of(
                new TodoResponseDto(1L, "이번 주 완료", true, today, today, null),
                new TodoResponseDto(2L, "일요일 독서", true, today, today, today.toLocalDate(),
                        null, 4L, TodoFrequency.WEEKLY, true))));
        when(diaries.findForWeek(eq(viewer), any(), any())).thenReturn(Page.empty());
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();

        String bookmarksHtml = mvc.perform(get("/board/bookmarks").header("User-Agent", "iPhone Mobile"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(bookmarksHtml)
                .contains("저장한 글", "사진이 없는 글")
                .containsOnlyOnce("/js/common/theme.js")
                .containsPattern("<a class=\"board-bookmark-thumbnail-link\"\\s+href=\"/board/view\\?id=42\">"
                        + "\\s*<img[^>]*src=\"/img/first-photo\\.webp\"[^>]*>\\s*</a>")
                .containsOnlyOnce("class=\"board-bookmark-thumbnail-link\"");
        mvc.perform(get("/todo")).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"WEEKLY\"")));
        mvc.perform(get("/todo/week")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("이번 주 완료")))
                .andExpect(content().string(containsString("매주 반복")));
        mvc.perform(get("/board/write")).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-draft-key=\"board:7\"")));
        mvc.perform(get("/diary/write")).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-draft-key=\"diary:7:new\"")));
    }

    @Test
    void onlyVerifiedGuestsSeeAppealFields() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(jwtManager.getLoginMember()).thenReturn(null);
        String guestHtml = mvc.perform(get("/appeal").param("email", "guest@example.test"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(guestHtml).contains("id=\"appealVerificationSend\"", "guest@example.test")
                .containsPattern("<fieldset id=\"appealFields\"[^>]*\\bhidden[^>]*\\bdisabled[^>]*>");

        Member viewer = Member.builder().id(7L).email("viewer@example.test").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        String signedInHtml = mvc.perform(get("/appeal")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(signedInHtml).contains("id=\"appealHistory\"")
                .doesNotContain("id=\"appealForm\"", "id=\"appealVerificationSend\"");
    }

    @Test
    void accountFlowMasksNumbersAndKeepsPageFilters() throws Exception {
        LocalDate date = LocalDate.of(2026, 12, 10);
        var row = new AccountFlowRow(7L, date.atStartOfDay(), AccountTransactionType.TRANSFER,
                AccountTransactionStatus.COMPLETED, "9191234", "9195678", 1000, 0);
        var report = new AccountFlowService.Report(date.minusDays(29), date,
                new PageImpl<>(List.of(row), PageRequest.of(1, 30), 61),
                new AccountFlowTotals(BigDecimal.valueOf(1000), BigDecimal.ZERO, BigDecimal.ZERO));
        when(flow.report(30, AccountTransactionType.TRANSFER, 1)).thenReturn(report);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String html = mvc.perform(get("/admin/account/transactions").param("days", "30")
                        .param("type", "TRANSFER").param("page", "1").header("User-Agent", "iPhone Mobile"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("1,000원", "이체 · 완료", "•••• 1234", "•••• 5678",
                        "days=30&amp;type=TRANSFER&amp;page=2", "aria-current=\"page\">계좌 거래")
                .doesNotContain("9191234", "9195678");
        mvc.perform(get("/admin/menu")).andExpect(status().isOk())
                .andExpect(content().string(containsString("/admin/ip-blocks")));
    }

    @Test
    void redisDashboardUsesSharedThemeAndAdminNavigation() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        mvc.perform(get("/admin/menu")).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/admin/redis\"")));
        var html = mvc.perform(get("/admin/redis").header("User-Agent", "iPhone Mobile"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).containsOnlyOnce("/js/common/theme.js")
                .contains("aria-current=\"location\">관리 메뉴", "/admin/event-logs?broker=REDIS",
                        "/js/admin/redis-operations.js", "id=\"redis-memo\"", "id=\"redis-service\"");
    }

    @Test
    void onlySessionsTabLoadsLoginHistory() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(1L).role(Role.ADMIN).build());
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String dashboard = mvc.perform(get("/admin/administrator")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(dashboard).contains("href=\"/admin/login-sessions\"", "id=\"system-status\"", "id=\"recent-report-list\"", "href=\"/admin/redis\"")
                .doesNotContain("id=\"system-incident-list\"", "id=\"token-session-list\"", "/js/admin/login-sessions.js");
        String sessions = mvc.perform(get("/admin/login-sessions")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse().getContentAsString();
        assertThat(sessions).contains("aria-current=\"page\">활성 로그인", "id=\"token-session-list\"", "/js/admin/login-sessions.js")
                .doesNotContain("/js/admin/main.js", "/js/admin/system-status.js");
    }

    @Test
    void historyLinksKeepStatusFilter() throws Exception {
        var incident = SystemIncident.builder().httpStatus(503).occurredAt(LocalDateTime.of(2026, 12, 6, 9, 0))
                .requestMethod("GET").requestPath("/test").exceptionType("HTTP").errorMessage("Unavailable").build();
        when(incidents.findHistory(1, HttpStatus.Series.SERVER_ERROR))
                .thenReturn(new PageImpl<>(List.of(incident), PageRequest.of(1, 30), 61));

        String html = MockMvcBuilders.webAppContextSetup(context).build()
                .perform(get("/admin/system/incidents").param("status", "5xx").param("page", "1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("5xx 기록 61건", ">503</span>",
                "href=\"/admin/system/incidents?status=5xx\" aria-current=\"page\">5xx</a>",
                "/admin/system/incidents?status=5xx&amp;page=0", "/admin/system/incidents?status=5xx&amp;page=1",
                "/admin/system/incidents?status=5xx&amp;page=2");
    }

    @Test
    void adminListsPreservePageAndSizeWhenNavigating() throws Exception {
        Member admin = Member.builder().id(4L).email("admin@example.test").name("관리자").role(Role.ADMIN).build();
        when(jwtManager.getLoginMember()).thenReturn(admin);
        var page = PageRequest.of(1, 2);
        var board = Board.builder().id(9L).member(admin).content("내용").build();
        when(boards.findAll(1, 2)).thenReturn(new PageView<>(List.of(new BoardResponseDto(board)), page, 3, 2));
        when(context.getBean(MemberService.class).findAll(1, 2))
                .thenReturn(new PageView<>(List.of(new MemberResponseDto(admin)), page, 3, 2));

        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        for (String path : List.of("/board/all", "/admin/memberCheck")) {
            String html = mvc.perform(get(path).param("page", "1").param("size", "2"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(html).contains("admin", path + "?page=0&amp;size=2", path + "?page=1&amp;size=2")
                    .doesNotContain("page=0&amp;page=");
        }
    }

    @Test
    void chatListShowsFourProfilesAtMostAndOnlyPositiveUnreadCounts() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").profile("/viewer.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        var peers = java.util.stream.IntStream.rangeClosed(1, 5)
                .mapToObj(i -> Member.builder().name("친구" + i).profile("/peer-" + i + ".png").build()).toList();
        var rows = java.util.stream.IntStream.rangeClosed(0, 5)
                .mapToObj(i -> new ChatRoomRow(ChatRoom.builder().roomId("sample-" + i).build(),
                        peers.subList(0, i), i == 1 ? 0 : i * 25L)).toList();
        when(context.getBean(ChatRoomMemberService.class).directory(viewer)).thenReturn(rows);
        String html = MockMvcBuilders.webAppContextSetup(context).build()
                .perform(get("/chat/chatList")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("친구1 친구2 친구3 친구4", "sample-1", "sample-5", ">99+</span>",
                        "class=\"profile1\"", "class=\"profile2\"", "class=\"profile3\"")
                .doesNotContain("sample-0", "친구5", "peer-5.png", ">0</span>");
    }

    @Configuration
    @EnableWebMvc
    @Import({ChatViewController.class, ChatPageFacade.class, BoardViewController.class, BoardViewFacade.class, DailyQuotes.class, BoardBookmarkFacade.class, CommentViewController.class,
            FavoriteViewController.class, FollowViewController.class, MobileViewModelAdvice.class,
            TodoViewController.class, WeekReviewFacade.class, DiaryViewController.class, AppealViewController.class,
            AdminViewController.class, AdminViewFacade.class, DeploymentMetadata.class})
    static class Config {
        @Bean ChatRoomMemberService roomMembers() { return mock(ChatRoomMemberService.class); }
        @Bean ChatRoomService rooms() { return mock(ChatRoomService.class); }
        @Bean RooftopRoom rooftop() { return new RooftopRoom(mock(RooftopJournal.class)); }
        @Bean AccountFlowService accountFlow() { return mock(AccountFlowService.class); }
        @Bean JwtManager jwtManager() { return mock(JwtManager.class); }
        @Bean BoardService boards() { return mock(BoardService.class); }
        @Bean BoardBookmarkService bookmarks() { return mock(BoardBookmarkService.class); }
        @Bean TodoService todos() { return mock(TodoService.class); }
        @Bean DiaryService diaries() { return mock(DiaryService.class); }
        @Bean DiaryFacade diaryFacade() { return mock(DiaryFacade.class); }
        @Bean FavoriteService favorites() { return mock(FavoriteService.class); }
        @Bean CommentService comments() { return mock(CommentService.class); }
        @Bean FollowService follows() { return mock(FollowService.class); }
        @Bean VisibilityAccessPolicy visibility() { return mock(VisibilityAccessPolicy.class); }
        @Bean MemberService memberService() { return mock(MemberService.class); }
        @Bean ForbiddenService forbiddenService() { return mock(ForbiddenService.class); }
        @Bean SystemIncidentService incidents() { return mock(SystemIncidentService.class); }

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
