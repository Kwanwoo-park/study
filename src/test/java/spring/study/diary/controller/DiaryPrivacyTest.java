package spring.study.diary.controller;

import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.H2JpaTest;
import spring.study.aws.service.ImageS3Service;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.service.JwtManager;
import spring.study.diary.entity.Diary;
import spring.study.diary.facade.DiaryApiFacade;
import spring.study.diary.facade.DiaryViewFacade;
import spring.study.diary.service.DiaryImageService;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.hasSize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@H2JpaTest
@Import({DiaryViewFacade.class, DiaryApiFacade.class, DiaryService.class, DiaryImageService.class})
class DiaryPrivacyTest {
    @Autowired private TestEntityManager em;
    @Autowired private DiaryApiFacade facade;
    @Autowired private DiaryViewFacade views;
    @MockitoBean private ImageS3Service s3;
    private final JwtManager auth = mock(JwtManager.class);
    private MockMvc mvc;
    private Member owner;

    @BeforeEach
    void setUp() {
        owner = member("writer", Role.USER);
        when(auth.requireMember()).thenReturn(owner);
        mvc = MockMvcBuilders.standaloneSetup(new DiaryApiController(facade, auth), new DiaryViewController(views, auth))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void olderClientsCannotPublishOnCreateOrEdit() throws Exception {
        mvc.perform(post("/api/diary/write").contentType(MediaType.APPLICATION_JSON).content("""
                {"title":"기록","content":"첫 줄","visibility":"PUBLIC"}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.diary.visibility").value("PRIVATE"));
        em.flush();
        Long id = em.getEntityManager().createQuery("select d.id from diary d where d.member=:owner", Long.class)
                .setParameter("owner", owner).getSingleResult();
        assertPrivateInDatabase(id);

        mvc.perform(patch("/api/diary/update").contentType(MediaType.APPLICATION_JSON).content("""
                {"id":%d,"title":"수정한 기록","content":"수정","visibility":"PUBLIC"}
                """.formatted(id))).andExpect(status().isOk()).andExpect(jsonPath("$.diary.visibility").value("PRIVATE"));
        assertPrivateInDatabase(id);

        mvc.perform(get("/api/diary/{id}", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.diary.title").value("수정한 기록"))
                .andExpect(jsonPath("$.diary.visibility").value("PRIVATE"));
        mvc.perform(get("/api/diary/list")).andExpect(jsonPath("$.diaries[0].visibility").value("PRIVATE"));
        mvc.perform(get("/api/diary/search").param("title", "기록"))
                .andExpect(jsonPath("$.diaries[0].visibility").value("PRIVATE"));
    }

    @Test
    void evenAnAdministratorCannotReadEditOrDeleteAnotherMembersDiary() throws Exception {
        Diary diary = em.persistAndFlush(Diary.builder().member(owner).title("기록").content("본문").build());
        Long id = diary.getId();
        when(auth.requireMember()).thenReturn(member("admin", Role.ADMIN));
        mvc.perform(get("/api/diary/list")).andExpect(jsonPath("$.totalCount").value(0));
        mvc.perform(get("/api/diary/search").param("title", "기록")).andExpect(jsonPath("$.totalCount").value(0));
        mvc.perform(get("/api/diary/{id}", id)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.diary").doesNotExist());
        mvc.perform(patch("/api/diary/update").contentType(MediaType.APPLICATION_JSON).content("""
                {"id":%d,"title":"다른 제목","content":"수정"}
                """.formatted(id))).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/diary/{id}", id)).andExpect(status().isBadRequest());
        assertPrivateInDatabase(id);
        assertThat(em.find(Diary.class, id).getTitle()).isEqualTo("기록");
    }

    @Test
    void initialPageAndFurtherRequestsReadAtMostThirtyDiaries() throws Exception {
        when(auth.getLoginMember()).thenReturn(owner);
        Member other = member("another", Role.USER);
        em.persist(Diary.builder().member(other).title("기록 비공개").content("본문").build());
        LocalDateTime writtenAt = LocalDateTime.of(2026, 12, 1, 12, 0);
        for (int number = 1; number <= 61; number++) {
            String title = number == 1 ? "첫 일기" : "기록 " + number;
            Diary diary = em.persist(Diary.builder().member(owner).title(title).content("본문").build());
            diary.changeRegisterTime(writtenAt);
        }
        em.flush();
        em.clear();

        mvc.perform(get("/diary/list")).andExpect(status().isOk())
                .andExpect(model().attribute("diaries", hasSize(30)))
                .andExpect(model().attribute("count", 61L))
                .andExpect(model().attribute("hasNext", true));
        mvc.perform(get("/api/diary/list").param("page", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diaries.length()").value(30))
                .andExpect(jsonPath("$.diaries[0].title").value("기록 31"))
                .andExpect(jsonPath("$.nextPage").value(2));
        mvc.perform(get("/api/diary/list").param("page", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(1))
                .andExpect(jsonPath("$.totalCount").value(61))
                .andExpect(jsonPath("$.diaries.length()").value(1))
                .andExpect(jsonPath("$.diaries[0].title").value("첫 일기"))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.nextPage").value(0));
        mvc.perform(get("/api/diary/search").param("title", "  ").param("page", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(0))
                .andExpect(jsonPath("$.totalCount").value(61))
                .andExpect(jsonPath("$.diaries").isEmpty())
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.nextPage").value(0));
        mvc.perform(get("/api/diary/search").param("title", "기록")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diaries.length()").value(30))
                .andExpect(jsonPath("$.totalCount").value(60))
                .andExpect(jsonPath("$.nextPage").value(1));
        mvc.perform(get("/api/diary/search").param("title", "기록").param("page", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diaries.length()").value(30))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void listAndSearchDoNotHydrateDiaryBodies() throws Exception {
        when(auth.getLoginMember()).thenReturn(owner);
        em.persist(Diary.builder().member(owner).title("검색 제목").content("비공개 본문".repeat(500)).build());
        em.flush();
        em.clear();
        Statistics stats = em.getEntityManager().unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long loaded = stats.getEntityLoadCount();
            long statements = stats.getPrepareStatementCount();
            for (String path : new String[]{"/api/diary/list", "/api/diary/search"}) {
                mvc.perform(get(path).param("title", "검색")).andExpect(status().isOk())
                        .andExpect(jsonPath("$.diaries[0].title").value("검색 제목"))
                        .andExpect(jsonPath("$.diaries[0].visibility").value("PRIVATE"))
                        .andExpect(jsonPath("$.diaries[0].content").doesNotExist());
            }
            assertThat(stats.getEntityLoadCount() - loaded).isZero();
            assertThat(stats.getPrepareStatementCount() - statements).isEqualTo(2);
        } finally {
            stats.setStatisticsEnabled(enabled);
        }
    }

    @Test
    void rejectsInvalidOffsetsBeforeLoadingTheListOrSearchResults() throws Exception {
        mvc.perform(get("/api/diary/list").param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/diary/search").param("title", "기록").param("page", String.valueOf(Integer.MAX_VALUE)))
                .andExpect(status().isBadRequest());
    }

    private void assertPrivateInDatabase(Long id) {
        em.flush();
        em.clear();
        Object value = em.getEntityManager().createNativeQuery("select visibility from diary where id = :id")
                .setParameter("id", id).getSingleResult();
        assertThat(value).isEqualTo("PRIVATE");
    }

    private Member member(String name, Role role) {
        return em.persistAndFlush(Member.builder().name(name).role(role).email(name + "@example.test")
                .pwd("unused").phone(name).birth("2000-01-01").profile("profile.png").build());
    }
}
