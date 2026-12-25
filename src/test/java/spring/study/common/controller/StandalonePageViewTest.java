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
import org.springframework.test.util.ReflectionTestUtils;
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
import spring.study.account.service.AccountService;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.controller.AdminViewController;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.facade.AdminViewFacade;
import spring.study.admin.service.SystemIncidentService;
import spring.study.admin.service.AccountFlowService;
import spring.study.appeal.controller.AppealViewController;
import spring.study.board.component.BoardDetailReader;
import spring.study.board.component.BoardPurchases;
import spring.study.board.controller.BoardPaymentController;
import spring.study.board.facade.BoardPaymentFacade;
import spring.study.board.controller.BoardViewController;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.dto.BoardSearchCard;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.dto.BoardSearchHit;
import spring.study.board.dto.PurchasedBoard;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.facade.BoardBookmarkFacade;
import spring.study.board.facade.BoardViewFacade;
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
import spring.study.report.controller.ReportViewController;
import spring.study.follow.controller.FollowViewController;
import spring.study.follow.service.FollowService;
import spring.study.diary.controller.DiaryViewController;
import spring.study.diary.facade.DiaryFacade;
import spring.study.diary.service.DiaryService;
import spring.study.member.controller.MemberViewController;
import spring.study.member.dto.MemberResponseDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.facade.MemberViewFacade;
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
import java.util.Optional;
import java.util.List;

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
    @Autowired IpLocationService ipLocations;
    @Autowired AccountFlowService flow;

    @Test
    void directPagesRenderViewerNavThemeAndContent() throws Exception {
        Member viewer = Member.builder().id(1L).email("viewer@example.test").profile("/img/viewer.png").role(Role.USER).build();
        Member author = Member.builder().id(2L).email("author@example.test").profile("/img/author.png").name("작성자").build();
        Board board = Board.builder().id(42L).member(author).content("게시글 본문\n다크모드에서도 읽을 수 있는 내용").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(boards.findOptional(42L)).thenReturn(Optional.of(board));
        when(favorites.reactions(viewer, 42L)).thenReturn(spring.study.common.dto.Reactions.EMPTY);
        when(boards.findById(42L)).thenReturn(board);
        when(boards.neighbors(42L, author, false)).thenReturn(new BoardService.Neighbors(0, 0));
        when(visibility.boardScope(author, viewer, board.getVisibility())).thenReturn(BoardScope.PUBLIC_ONLY);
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
            int navigationStart = html.indexOf("<nav class=\"navi\"");
            assertThat(navigationStart).isNotNegative();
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
                    .contains(viewer.getProfile(), "profile-icon", "data-theme=\"system\"", "id=\"navMoreLinks\"")
                    .containsOnlyOnce("href=\"/memos\"")
                    .doesNotContain(author.getProfile());
            Files.writeString(output.resolve(route.getKey() + ".html"), html);
        }
    }

    @Test
    void wordRequestsKeepTheirDestinationWhenLoginIsRequired() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(null);
        MockMvcBuilders.webAppContextSetup(context).build()
                .perform(get("/report").param("targetType", "FORBIDDEN_WORD"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/member/login?*url=/report?targetType=FORBIDDEN_WORD"));
    }

    @Test
    void wordRequestsUseTheReportFormAndOnlyLegacyRowsRemainSelectable() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(9L).role(Role.ADMIN)
                .email("admin@example.test").profile("/img/p.png").build());
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        mvc.perform(get("/forbidden/list")).andExpect(redirectedUrl("/report?targetType=FORBIDDEN_WORD"));
        String mine = mvc.perform(get("/report/my")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(mine).contains("href=\"/report?targetType=FORBIDDEN_WORD\"")
                .containsSubsequence("aria-label=\"고객센터\"", "href=\"/report/my\"", "href=\"/bug-report\"", "href=\"/appeal\"");
        String form = mvc.perform(get("/report").param("targetType", "FORBIDDEN_WORD"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(form).contains("id=\"word\"", "maxlength=\"100\"", "id=\"reason\"")
                .containsSubsequence("/js/report/format.js", "/js/report/form.js")
                .doesNotContain("id=\"targetIdDisplay\"", "id=\"risk\"");
        String ordinary = mvc.perform(get("/report").param("targetType", "BOARD").param("targetId", "42"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(ordinary).contains("id=\"targetIdDisplay\"", "data-value=\"42\"").doesNotContain("id=\"word\"");

        when(context.getBean(ForbiddenService.class).findAll()).thenReturn(List.of(
                Forbidden.builder().id(1L).word("이전신청").risk(Risk.HIGH).status(Status.PROPOSAL).build(),
                Forbidden.builder().id(2L).word("승인단어").risk(Risk.LOW).status(Status.APPROVAL).build()));
        String words = mvc.perform(get("/admin/forbidden/word/list")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(words).contains("이전신청", "승인단어", "href=\"/admin/report\"")
                .containsOnlyOnce("admin-forbidden-checkbox");
    }

    @Test
    void personalRecordsKeepTheMemoExitGuardAndPrivateDiary() throws Exception {
        String memo = context.getBean(SpringTemplateEngine.class).process("memo/memos", new Context());
        assertThat(memo).contains("aria-current=\"page\">메모", "id=\"memo-app\"")
                .containsPattern("href=\"/diary/list\"[^>]*data-memo-navigation")
                .containsPattern("href=\"/todo/week\"[^>]*data-memo-navigation")
                .containsPattern("href=\"/studio\\?review=1#month\"[^>]*data-memo-navigation");
        var viewer = Member.builder().id(17L).email("records@example.test").role(Role.USER).profile("/img/user.png").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        String diary = MockMvcBuilders.webAppContextSetup(context).build().perform(get("/diary/list"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(diary).containsOnlyOnce("id=\"records-menu\"")
                .contains("aria-current=\"page\">일기", "나만 볼 수 있는 일기", "href=\"/diary/write\"", "월간 회고")
                .doesNotContain("id=\"visibility\"");
    }

    @Test
    void standaloneMemberPagesLoadOnlyTheTitleFeed() {
        var engine = context.getBean(SpringTemplateEngine.class);
        var model = new Context();
        for (var view : List.of("memo/memos", "member/devices", "playground/rooftop")) {
            assertThat(engine.process(view, model)).as(view)
                    .containsSubsequence("/js/common/read.js", "/js/common/common.js", "data-title-only")
                    .containsOnlyOnce("/js/common/common.js")
                    .doesNotContain("/js/common/call-alerts.js");
        }
    }

    @Test
    void workspaceHasOneCalendarAndOneNotificationFeedInBothLayouts() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        var viewer = Member.builder().id(7L).email("viewer@example.test").profile("/img/viewer.png").role(Role.USER).build();
        var html = mvc.perform(get("/studio").flashAttr("member", viewer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).containsSubsequence("href=\"#today\"", "href=\"#month\"", "href=\"/todo\"", "href=\"#rooms\"", "href=\"#folders\"")
                .containsOnlyOnce("/js/common/calendar.js").containsOnlyOnce("/js/common/common.js")
                .containsSubsequence("/js/studio/kit.js", "/js/studio/organizer.js", "/js/studio/work.js")
                .doesNotContain("/organizer?", "/js/organizer.js", "data-title-only", "href=\"#ops\"");
        var embedded = mvc.perform(get("/studio").flashAttr("member", viewer).param("embedded", "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(embedded).contains("data-title-only", "id=\"studio-nav\"")
                .containsOnlyOnce("/js/common/common.js").doesNotContain("id=\"notification-nav-icon\"");
    }

    @Test
    void profileGallerySharesScriptsAndKeepsViewerAndAuthorSeparate() throws Exception {
        var viewer = Member.builder().id(1L).email("viewer@example.test").profile("/viewer.png").role(Role.USER).build();
        var author = Member.builder().id(2L).email("author@example.test").profile("/author.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(context.getBean(MemberService.class).findById(2L)).thenReturn(author);
        when(visibility.boardScope(author, viewer, author.getVisibility())).thenReturn(BoardScope.PUBLIC_ONLY);
        when(boards.countByMember(author, false)).thenReturn(3L);
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        var own = mvc.perform(get("/member/detail").param("email", viewer.getEmail()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(own).containsOnlyOnce("id=\"studio-profile-card\"").contains("아직 게시글이 없어요.")
                .doesNotContain("data-owner=", "id=\"follow\"");
        var gallery = mvc.perform(get("/member/search/detail").param("id", "2"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("email", viewer.getEmail()))
                .andExpect(model().attribute("member", author))
                .andExpect(model().attribute("board_count", 3L))
                .andReturn().getResponse().getContentAsString();

        assertThat(gallery).contains("data-owner=\"2\"", "id=\"follow\"").doesNotContain("아직 게시글이 없어요.")
                .containsOnlyOnce("/js/member/list.js")
                .containsSubsequence("/js/lib/jquery.min.js", "/js/lib/bootstrap.min.js",
                        "/js/member/list.js", "/js/follow/modal.js", "/js/favorite/modal.js");
        assertBoardAssets(own);
        assertBoardAssets(gallery);
        for (String type : List.of("follower", "following", "favorite")) {
            for (String suffix : List.of("", "Overlay", "Body", "Close")) {
                assertThat(gallery).containsOnlyOnce("id=\"" + type + "Modal" + suffix + "\"");
            }
        }
    }

    private void assertBoardAssets(String html) {
        assertThat(html).containsOnlyOnce("/css/board/content.css")
                .containsOnlyOnce("id=\"board-share\"").containsOnlyOnce("id=\"commentModal\"")
                .containsOnlyOnce("/js/board/common-actions.js").containsOnlyOnce("/js/board/bookmarks.js")
                .containsSubsequence("/js/comment/panel.js", "/js/comment/modal.js")
                .containsSubsequence("/js/studio/kit.js", "/js/studio/social.js", "/js/board/common-actions.js")
                .containsSubsequence("/js/common/blocks.js", "/js/board/content.js");
    }

    @Test
    void profileCountsUseTheSameVisibilityScopeAsTheAuthorsFeed() throws Exception {
        var viewer = Member.builder().id(7L).email("reader@example.test").role(Role.USER).build();
        var author = Member.builder().id(9L).email("private@example.test").profile("/private.png")
                .visibility(CommonVisibility.PRIVATE).role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        when(context.getBean(MemberService.class).findMember(author.getEmail())).thenReturn(author);
        when(visibility.boardScope(author, viewer, author.getVisibility()))
                .thenReturn(BoardScope.DENIED, BoardScope.INCLUDING_PRIVATE);
        when(boards.countByMember(author, true)).thenReturn(4L);
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        mvc.perform(get("/member/search/detail").param("email", author.getEmail()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/member/search/detail").param("email", author.getEmail()).param("source", "chat"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("status", true))
                .andExpect(model().attribute("board_count", 4L))
                .andExpect(content().string(containsString("id=\"chatMemberDetailBack\"")));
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

        String html = MockMvcBuilders.webAppContextSetup(context).build().perform(get("/board/view").param("id", "43"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"like_cnt43\">3</label>")))
                .andExpect(content().string(containsString("id=\"comment_cnt43\">7</label>")))
                .andReturn().getResponse().getContentAsString();
        assertBoardAssets(html);
        assertThat(html).contains("data-saved=\"true\"")
                .containsSubsequence("/js/board/editor.js", "/js/board/view.js")
                .doesNotContain("/js/follow/modal.js", "/js/board/pager.js");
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
    void paidPostHtmlOnlyIncludesTheIntroBeforePurchase() throws Exception {
        var viewer = Member.builder().id(11L).email("buyer@example.test").profile("/img/viewer.png").role(Role.USER).build();
        var author = Member.builder().id(12L).email("seller@example.test").profile("/img/author.png").name("작성자").build();
        author.receiveSupportIn("91988888");
        var post = Board.builder().id(91L).member(author).content("구매자에게만 보이는 본문").build();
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
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String locked = mvc.perform(get("/board/view?id=91")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(locked).contains("오늘의 여행 기록", "1,250원 결제하고 읽기", "id=\"boardCheckout\"", "/js/board/payment.js")
                .doesNotContain(post.getContent(), "private/paid-board/", "91999999", "main_img91", "id=\"editContent\"", "후원하기");
        String unlocked = mvc.perform(get("/board/view?id=91")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(unlocked).contains(post.getContent(), "구매 완료", "/api/boardImg/paid/91/33", "작성자 후원하기", "/account/payments?support=12")
                .doesNotContain("private/paid-board/", "91999999", "91988888", "id=\"boardCheckout\"");
        var output = Path.of("build", "standalone-pages");
        Files.createDirectories(output);
        Files.writeString(output.resolve("checkout.html"), locked);
        String payments = mvc.perform(get("/account/payments")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(payments).contains("받은 후원", "보낸 후원", "더치페이", "후원 설정", "/js/account/payments.js");
        Files.writeString(output.resolve("payments.html"), payments);
        Files.writeString(output.resolve("paid-write.html"), mvc.perform(get("/board/write")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        when(context.getBean(BoardPurchases.class).list(viewer, 0)).thenReturn(new PageImpl<>(List.of(new PurchasedBoard(91L, "작성자", "오늘의 여행 기록",
                1250, LocalDateTime.of(2026, 12, 21, 10, 10)))));
        assertThat(mvc.perform(get("/board/purchases")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse().getContentAsString())
                .contains("오늘의 여행 기록", "1,250원", "2026.12.21", "/board/view?id=91");
    }

    @Test
    void standaloneSearchAcceptsLegacyFeedLinks() throws Exception {
        Member viewer = Member.builder().id(7L).email("viewer@example.test").profile("/img/viewer.png").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();

        MvcResult result = mvc.perform(get("/board/main")).andExpect(status().isOk()).andReturn();
        String feed = result.getResponse().getContentAsString();
        assertBoardAssets(feed);
        assertThat(feed).containsSubsequence("/js/board/pager.js", "/js/board/main.js")
                .doesNotContain("/js/follow/modal.js", "/js/board/editor.js");
        assertThat(feed).containsOnlyOnce("/css/common/navigation.css")
                .containsSubsequence("/css/lib/bootstrap.min.css", "/css/common/common.css")
                .containsPattern("<dialog\\b(?![^>]*\\sopen\\b)[^>]*id=\"records-menu\"")
                .containsOnlyOnce("id=\"feed-posts\"")
                .containsOnlyOnce("id=\"personal-hub\"")
                .contains("action=\"/search\"", "name=\"query\"", "href=\"/search\"", "href=\"/studio#folders\"")
                .containsPattern("<details\\b(?![^>]*\\sopen\\b)[^>]*id=\"personal-hub\"")
                .doesNotContain("id=\"board-query\"", "오늘의 명언", "daily-quote");

        mvc.perform(get("/board/main").param("query", "C++ & Java").param("savedOnly", "true"))
                .andExpect(redirectedUrl("/search?query=C%2B%2B+%26+Java&scope=SAVED"));

        var hit = new BoardSearchHit(42L, "작성자", "C++ & Java 댓글");
        var matches = new org.springframework.data.domain.SliceImpl<>(List.of(hit), PageRequest.of(0, 10), true);
        when(boards.searchCards(viewer, "C++ & Java", true, null, 0))
                .thenReturn(List.of(new BoardSearchCard(BoardSearchGroup.COMMENT, matches)));
        String search = mvc.perform(get("/board/search").param("query", "C++ & Java").param("savedOnly", "true")
                        .header("User-Agent", "iPhone Mobile"))
                .andExpect(status().isOk()).andExpect(model().attribute("email", viewer.getEmail()))
                .andReturn().getResponse().getContentAsString();
        assertThat(search).contains("action=\"/search\"", "value=\"C++ &amp; Java\"", "href=\"/board/main\"",
                        "id=\"board-search-results\"", "mobile-view")
                .contains("data-scope=\"SAVED\"", "aria-current=\"page\"")
                .containsOnlyOnce("class=\"board-match-card\"")
                .contains(">댓글</h2>", "href=\"/board/view?id=42\"", "group=COMMENT&amp;page=1")
                .doesNotContain(">답글</h2>");
    }

    @Test
    void unifiedSearchSupportsAllScopesAndLegacyProfileLinks() throws Exception {
        var viewer = Member.builder().id(14L).email("search@example.test").profile("/img/viewer.png").role(Role.USER).build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        for (String scope : List.of("ALL", "MEMBER", "BOARD", "SAVED", "DIARY", "CHAT", "MEMO", "TODO", "VIDEO")) {
            String page = mvc.perform(get("/search").param("scope", scope).param("query", "C++ & Java"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(view().name("search/index")).andExpect(model().attribute("scope", scope))
                    .andReturn().getResponse().getContentAsString();
            assertThat(page).containsOnlyOnce("id=\"search-form\"").contains("통합 검색", "value=\"C++ &amp; Java\"",
                    "data-scope=\"MEMBER\"", "data-scope=\"BOARD\"", "data-scope=\"SAVED\"", "/js/search/page.js");
            if (scope.equals("MEMBER")) {
                assertThat(page).containsOnlyOnce("id=\"member-search-more\"").contains("maxlength=\"255\"");
                var output = Files.createDirectories(Path.of("build", "standalone-pages"));
                Files.writeString(output.resolve("member-search.html"), page);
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
        MockMvcBuilders.webAppContextSetup(context).build()
                .perform(get("/board/search?query=coffee&savedOnly=true"))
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
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();

        mvc.perform(get("/board/bookmarks").param("page", "2"))
                .andExpect(redirectedUrl("/studio#folders"));
        String todo = mvc.perform(get("/todo")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(todo).contains("value=\"WEEKLY\"", "value=\"RANGE\"", "id=\"todoEndDate\"")
                .containsSubsequence("id=\"task-tabs\"", "href=\"#personal\"", "href=\"#group\"", "href=\"#focus\"")
                .containsSubsequence("/js/studio/kit.js", "/js/todo/list.js", "/js/todo/workspace.js");
        mvc.perform(get("/todo/week")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(containsString("aria-current=\"page\">주간 회고")))
                .andExpect(content().string(containsString("이번 주 완료")))
                .andExpect(content().string(containsString(today.toLocalDate().minusDays(2) + " ~ " + today.toLocalDate())))
                .andExpect(content().string(containsString("매주 반복")));
        mvc.perform(get("/board/write")).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-draft-key=\"board:7\"")));
        String editor = mvc.perform(get("/diary/write")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(editor).contains("data-draft-key=\"diary:7:new\"", "일기는 나만 볼 수 있습니다.")
                .doesNotContain("id=\"visibility\"", "diary-visibility-field");
    }

    @Test
    void onlyVerifiedGuestsSeeAppealFields() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(jwtManager.getLoginMember()).thenReturn(null);
        String guestHtml = mvc.perform(get("/appeal").param("email", "guest@example.test"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(guestHtml).contains("id=\"appealVerificationSend\"", "guest@example.test")
                .doesNotContain("aria-label=\"고객센터\"")
                .containsPattern("<fieldset id=\"appealFields\"[^>]*\\bhidden[^>]*\\bdisabled[^>]*>");

        Member viewer = Member.builder().id(7L).email("viewer@example.test").build();
        when(jwtManager.getLoginMember()).thenReturn(viewer);
        String signedInHtml = mvc.perform(get("/appeal")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(signedInHtml).contains("id=\"appealHistory\"", "aria-label=\"고객센터\"")
                .doesNotContain("id=\"appealForm\"", "id=\"appealVerificationSend\"");
    }

    @Test
    void accountFlowMasksNumbersAndKeepsPageFilters() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(1L).role(Role.ADMIN).build());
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
        String menu = mvc.perform(get("/admin/menu")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(menu).contains("/admin/ip-blocks").doesNotContain("/admin/github");
    }

    @Test
    void redisDashboardUsesSharedThemeAndAdminNavigation() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(1L).role(Role.ADMIN).build());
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
    void adminConsoleOnlyStartsTheSelectedView() throws Exception {
        var admin = Member.builder().id(1L).role(Role.ADMIN).build();
        when(jwtManager.getLoginMember()).thenReturn(admin);
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String menu = mvc.perform(get("/admin/menu")).andExpect(status().isOk())
                .andExpect(view().name("admin/administrator")).andExpect(model().attribute("toolsOpen", true))
                .andReturn().getResponse().getContentAsString();
        assertThat(menu).containsPattern("<details[^>]*id=\"admin-tools\"[^>]* open")
                .contains("id=\"admin-tools\"", "/admin/operations", "/admin/service-review",
                "/admin/report/bugs", "/admin/ip-blocks", "/admin/recommendation", "/admin/kafka")
                .doesNotContain("/js/admin/operations.js", "/studio#ops");
        String ops = mvc.perform(get("/admin/operations").param("trace", "sample")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(view().name("admin/administrator"))
                .andReturn().getResponse().getContentAsString();
        assertThat(ops).containsOnlyOnce("/js/admin/console.js")
                .contains("aria-current=\"page\">운영 도구", "href=\"#traces\"")
                .containsSubsequence("/js/studio/kit.js", "/js/admin/diagnostics.js", "/js/admin/operations.js")
                .doesNotContain("/js/studio/work.js", "/js/admin/system-status.js", "id=\"system-status\"");
        String review = mvc.perform(get("/admin/service-review")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(view().name("admin/administrator"))
                .andReturn().getResponse().getContentAsString();
        assertThat(review).contains("aria-current=\"page\">서비스 점검", "푸시 발송", "일별 이용", "계좌 거래 대사")
                .doesNotContain("/js/admin/operations.js", "/js/admin/system-status.js");
    }

    @Test
    void onlySessionsTabLoadsLoginHistory() throws Exception {
        when(jwtManager.getLoginMember()).thenReturn(Member.builder().id(1L).role(Role.ADMIN).build());
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String dashboard = mvc.perform(get("/admin/administrator")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(dashboard).contains("href=\"/admin/login-sessions\"", "id=\"system-status\"", "id=\"recent-report-list\"", "href=\"/admin/redis\"")
                .contains("id=\"system-tab-cpu\"", "id=\"system-tab-memory\"", "id=\"system-tab-disk\"",
                        "id=\"system-tab-heap\"", "id=\"system-tab-redis\"", "id=\"system-pause\"", "id=\"system-graph\"")
                .doesNotContain("id=\"system-incident-list\"", "id=\"token-session-list\"", "/js/admin/login-sessions.js");
        Files.writeString(Files.createDirectories(Path.of("build", "standalone-pages")).resolve("admin-performance.html"), dashboard);
        String sessions = mvc.perform(get("/admin/login-sessions")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse().getContentAsString();
        assertThat(sessions).contains("aria-current=\"page\">활성 로그인", "id=\"token-session-list\"", "/js/admin/login-sessions.js")
                .doesNotContain("/js/admin/main.js", "/js/admin/system-status.js");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void incidentHistoryShowsCachedLocationsAndOnlyOffersLookupsForUncachedAddresses(boolean externalLookup) throws Exception {
        var cached = incident(11L, "192.0.2.10");
        var uncached = incident(12L, "192.0.2.11");
        var unknown = incident(13L, "UNKNOWN");
        when(ipLocations.externalEnabled()).thenReturn(externalLookup);
        when(incidents.findHistory(0, null)).thenReturn(new PageImpl<>(List.of(cached, uncached, unknown),
                PageRequest.of(0, 30), 3_000));
        when(ipLocations.cachedLocations(List.of("192.0.2.10", "192.0.2.11", "UNKNOWN"))).thenReturn(Map.of(
                "192.0.2.10", new IpLocationResponse("대한민국", null, null, "대한민국", true, "KR"),
                "UNKNOWN", IpLocationResponse.unknown()));

        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String html = mvc.perform(get("/admin/system/incidents")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("기록 3000건", "· 대한민국", "· 지역 확인 불가", "1 / 100 페이지", "IP 192.0.2.*")
                .doesNotContain("data-request-ip", cached.getRequestIp(), uncached.getRequestIp());
        if (externalLookup) {
            assertThat(html).contains("data-incident-id=\"12\"")
                    .containsPattern("data-request-group=\"[0-9]+\"")
                    .containsOnlyOnce(">지역 조회</button>")
                    .doesNotContain("data-incident-id=\"11\"", "data-incident-id=\"13\"");
        } else {
            assertThat(html).doesNotContain("data-incident-id", "data-request-group", ">지역 조회</button>");
        }
    }

    private static SystemIncident incident(long id, String ip) {
        var incident = SystemIncident.builder().httpStatus(500).occurredAt(LocalDateTime.of(2026, 12, 6, 9, 0))
                .requestMethod("GET").requestPath("/test").requestIp(ip).exceptionType("HTTP").errorMessage("Error").build();
        ReflectionTestUtils.setField(incident, "id", id);
        return incident;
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
        assertThat(html).contains("친구1 친구2 친구3 친구4", "id=\"room-filter\"", ">99+</span>",
                        "href=\"/chat/chatRoom?roomId=sample-1\"", "href=\"/chat/chatRoom?roomId=sample-5\"",
                        "class=\"profile1\"", "class=\"profile2\"", "class=\"profile3\"")
                .doesNotContain("sample-0", "친구5", "peer-5.png", ">0</span>");
    }

    @Configuration
    @EnableWebMvc
    @Import({SearchViewController.class, BoardPaymentController.class, ChatViewController.class, ChatPageFacade.class, BoardViewController.class, BoardViewFacade.class, BoardDetailReader.class, BoardBookmarkFacade.class, CommentViewController.class,
            FavoriteViewController.class, FollowViewController.class, MobileViewModelAdvice.class,
            MemberViewController.class, MemberViewFacade.class,
            TodoViewController.class, WeekReviewFacade.class, DiaryViewController.class, AppealViewController.class,
            ReportViewController.class, ForbiddenViewController.class,
            AdminViewController.class, AdminViewFacade.class, DeploymentMetadata.class})
    static class Config {
        @Bean spring.study.admin.controller.ServiceReviewController serviceReview(DeploymentMetadata deployment) {
            var ledger = mock(spring.study.admin.service.LedgerCheck.class);
            when(ledger.latest()).thenReturn(new spring.study.admin.dto.Audit(LocalDateTime.now(), 1, 0, List.of()));
            var push = mock(spring.study.notification.push.PushDelivery.class);
            when(push.summary(any())).thenReturn(new spring.study.notification.push.PushDelivery.Summary("ANDROID", 0, 0, 0, 0, 0));
            return new spring.study.admin.controller.ServiceReviewController(new spring.study.admin.facade.ServiceReviewFacade(
                    ledger, push, mock(spring.study.admin.component.ActivitySummary.class), deployment));
        }
        @Bean spring.study.studio.StudioPage studioPage() {
            return new spring.study.studio.StudioPage(mock(spring.study.studio.ops.Maintenance.class));
        }
        @Bean ChatRoomMemberService roomMembers() { return mock(ChatRoomMemberService.class); }
        @Bean ChatRoomService rooms() { return mock(ChatRoomService.class); }
        @Bean RooftopRoom rooftop() { return new RooftopRoom(mock(RooftopJournal.class)); }
        @Bean AccountFlowService accountFlow() { return mock(AccountFlowService.class); }
        @Bean AccountService accounts() { return mock(AccountService.class); }
        @Bean JwtManager jwtManager() { return mock(JwtManager.class); }
        @Bean BoardService boards() { return mock(BoardService.class); }
        @Bean BoardPurchases purchases() { return mock(BoardPurchases.class); }
        @Bean spring.study.payment.PaymentController paymentPage(JwtManager jwt) {
            return new spring.study.payment.PaymentController(jwt, mock(spring.study.payment.SupportFacade.class),
                    mock(spring.study.payment.SplitBillFacade.class), mock(spring.study.common.facade.ModerationFacade.class));
        }
        @Bean BoardPaymentFacade paymentFacade() { return new BoardPaymentFacade(boards(), visibility(), purchases(), null, null, null); }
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
