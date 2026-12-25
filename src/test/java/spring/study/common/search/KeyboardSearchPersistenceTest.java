package spring.study.common.search;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.aws.service.ImageS3Service;
import spring.study.collection.controller.CollectionApiController;
import spring.study.collection.entity.Collection;
import spring.study.collection.facade.CollectionFacade;
import spring.study.collection.service.CollectionService;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.JwtManager;
import spring.study.diary.dto.DiaryListResponseDto;
import spring.study.diary.entity.Diary;
import spring.study.diary.service.DiaryService;
import spring.study.follow.entity.Follow;
import spring.study.forbidden.dto.ForbiddenResponseDto;
import spring.study.forbidden.entity.Forbidden;
import spring.study.forbidden.entity.Risk;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.member.dto.MemberSearchResponseDto;
import spring.study.member.dto.MemberSearchPage;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.memo.dto.MemoRequestDto;
import spring.study.memo.dto.MemoSummaryDto;
import spring.study.memo.entity.MemoColor;
import spring.study.memo.service.MemoService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({MemberService.class, DiaryService.class, MemoService.class, ForbiddenService.class, CollectionService.class})
class KeyboardSearchPersistenceTest {
    @Autowired private TestEntityManager em;
    @Autowired private MemberService members;
    @Autowired private DiaryService diaries;
    @Autowired private MemoService memos;
    @Autowired private ForbiddenService forbidden;
    @Autowired private CollectionService collections;

    @Test
    void memberSearchAppliesVisibilityToBothLiteralAndConvertedNames() {
        var viewer = member("first", "Test ㅅㄷㄴㅅ");
        viewer.changeVisibility(CommonVisibility.PRIVATE);
        member("second", "ㅅㄷㄴㅅ only");
        var legacy = member("third", "안녕");
        legacy.changeProfile("KakaoTalk_Photo_2023-04-14-21-36-15.jpeg");
        var friend = member("friend", "Test friend");
        friend.changeVisibility(CommonVisibility.PRIVATE);
        var hidden = member("hidden", "Test hidden");
        hidden.changeVisibility(CommonVisibility.PRIVATE);
        em.persist(Follow.builder().follower(viewer).following(friend).build());
        em.persist(Follow.builder().follower(hidden).following(viewer).build());
        em.flush();
        em.clear();

        assertThat(members.findMembersByName(viewer, " ㅅㄷㄴㅅ ", null).getContent()).extracting(MemberSearchResponseDto::name)
                .containsExactlyInAnyOrder("Test ㅅㄷㄴㅅ", "ㅅㄷㄴㅅ only", "Test friend");
        assertThat(members.findMembersByName(viewer, "hidden", null)).isEmpty();
        assertThat(members.findMembersByName(viewer, "dkssud", null).getContent()).containsExactly(
                new MemberSearchResponseDto(legacy.getId(), "안녕", Member.DEFAULT_PROFILE));
        assertThat(members.findMembersByName(null, "dkssud", null)).isEmpty();
        assertThat(members.findMembersByName(viewer, " ", null)).isEmpty();
    }

    @Test
    void memberSearchLimitsResultsAndAppliesVisibilityBeforePaging() {
        var viewer = member("viewer", "viewer");
        var first = member("oldest", "안녕");
        member("hidden", "안녕").changeVisibility(CommonVisibility.PRIVATE);
        for (int i = 0; i < 20; i++) member("match" + i, "안녕");
        member("secret", "안녕").changeVisibility(CommonVisibility.PRIVATE);

        var page = MemberSearchPage.from(members.findMembersByName(viewer, "dkssud", null));
        assertThat(page.list()).hasSize(20).extracting(MemberSearchResponseDto::id)
                .isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(page.nextBeforeId()).isEqualTo(page.list().get(19).id());
        member("new", "안녕");
        var last = MemberSearchPage.from(members.findMembersByName(viewer, "dkssud", page.nextBeforeId()));
        assertThat(last.list()).extracting(MemberSearchResponseDto::id).containsExactly(first.getId());
        assertThat(last.nextBeforeId()).isNull();
    }

    @Test
    void memberSearchChecksInputBeforeGeneratingKeyboardVariants() {
        var viewer = member("viewer", "viewer");
        assertThat(members.findMembersByName(viewer, "a".repeat(255), null)).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> members.findMembersByName(viewer, "a".repeat(256), null));
        assertThatIllegalArgumentException().isThrownBy(() -> members.findMembersByName(viewer, "name", 0L));
    }

    @Test
    void personalSearchKeepsOwnerAndMemoFiltersAndCountsConvertedDiaryMatches() {
        Member owner = member("first", "Diary owner");
        Member other = member("second", "Other owner");
        em.persist(Diary.builder().member(owner).title("Test 일기").content("본문").build());
        em.persist(Diary.builder().member(owner).title("ㅅㄷㄴㅅ 일기").content("본문").build());
        em.persist(Diary.builder().member(other).title("다른 회원 Test 일기").content("본문").build());
        memos.create(new MemoRequestDto("내 메모", "안녕", MemoColor.MINT, true, null), owner);
        memos.create(new MemoRequestDto("내 고정하지 않은 메모", "안녕", MemoColor.MINT, false, null), owner);
        memos.create(new MemoRequestDto("다른 회원 메모", "안녕", MemoColor.MINT, true, null), other);

        var firstPage = diaries.searchByTitle(owner, "ㅅㄷㄴㅅ", 0, 1);
        assertThat(firstPage.getTotalElements()).isEqualTo(2);
        assertThat(firstPage.getContent()).extracting(DiaryListResponseDto::getTitle).containsExactly("ㅅㄷㄴㅅ 일기");
        assertThat(diaries.searchByTitle(owner, "ㅅㄷㄴㅅ", 1, 1).getContent())
                .extracting(DiaryListResponseDto::getTitle).containsExactly("Test 일기");
        assertThat(memos.list(owner, "dkssud", true, MemoColor.MINT, 0).content())
                .extracting(MemoSummaryDto::title).containsExactly("내 메모");
    }

    @Test
    void forbiddenSearchKeepsModerationExact() {
        em.persist(Forbidden.builder().word("Test").status(Status.APPROVAL).risk(Risk.HIGH).build());

        assertThat(forbidden.findByWord("ㅅㄷㄴㅅ")).extracting(ForbiddenResponseDto::getWord).containsExactly("Test");
        assertThat(forbidden.findWordList(Status.APPROVAL, "ㅅㄷㄴㅅ")).isZero();
    }

    @Test
    void collectionSearchFindsOlderOwnedDescriptionsAcrossFilteredPages() throws Exception {
        Member owner = member("first", "Collection owner");
        Member other = member("second", "Other owner");
        collect(owner, "Test 사진");
        collect(owner, "ㅅㄷㄴㅅ 스크랩");
        collect(owner, "안녕 사진");
        for (int number = 1; number <= 31; number++) collect(owner, "최근 소장본 " + number);
        collect(other, "다른 회원 Test");

        JwtManager jwt = mock(JwtManager.class);
        when(jwt.requireMember()).thenReturn(owner);
        var mvc = MockMvcBuilders.standaloneSetup(new CollectionApiController(
                new CollectionFacade(collections, mock(ImageS3Service.class)), jwt)).build();

        mvc.perform(get("/api/collection/load")).andExpect(status().isOk())
                .andExpect(jsonPath("$.collection.length()").value(30))
                .andExpect(jsonPath("$.collection[0].description").value("최근 소장본 31"))
                .andExpect(jsonPath("$.nextCursor").value(2));
        mvc.perform(get("/api/collection/load").param("query", "ㅅㄷㄴㅅ").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.collection[0].description").value("ㅅㄷㄴㅅ 스크랩"))
                .andExpect(jsonPath("$.nextCursor").value(2));
        mvc.perform(get("/api/collection/load").param("query", "ㅅㄷㄴㅅ").param("limit", "1").param("cursor", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.collection[0].description").value("Test 사진"))
                .andExpect(jsonPath("$.nextCursor").value(0));
        mvc.perform(get("/api/collection/load").param("query", "dkssud")).andExpect(status().isOk())
                .andExpect(jsonPath("$.collection.length()").value(1))
                .andExpect(jsonPath("$.collection[0].description").value("안녕 사진"));
    }

    private void collect(Member owner, String description) {
        em.persist(Collection.builder().member(owner).description(description).imgSrc("photo.png").url("").build());
    }

    private Member member(String id, String name) {
        return em.persist(Member.builder().email(id + "@example.test").pwd("unused").name(name)
                .phone("010" + String.format("%08d", Integer.toUnsignedLong(id.hashCode()) % 100000000))
                .birth("2000-01-01").profile("profile.png").role(Role.USER).build());
    }
}
