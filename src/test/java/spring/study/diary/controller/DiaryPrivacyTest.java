package spring.study.diary.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.aws.service.ImageS3Service;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.service.JwtManager;
import spring.study.diary.entity.Diary;
import spring.study.diary.facade.DiaryFacade;
import spring.study.diary.service.DiaryImageService;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({DiaryFacade.class, DiaryService.class, DiaryImageService.class})
class DiaryPrivacyTest {
    @Autowired private TestEntityManager em;
    @Autowired private DiaryFacade facade;
    @MockitoBean private ImageS3Service s3;
    private final JwtManager auth = mock(JwtManager.class);
    private MockMvc mvc;
    private Member owner;

    @BeforeEach
    void setUp() {
        owner = member("writer", Role.USER);
        when(auth.requireMember()).thenReturn(owner);
        mvc = MockMvcBuilders.standaloneSetup(new DiaryApiController(facade, auth))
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
        var diary = em.persistAndFlush(Diary.builder().member(owner).title("기록").content("본문").build());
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

    private void assertPrivateInDatabase(Long id) {
        em.flush();
        em.clear();
        var value = em.getEntityManager().createNativeQuery("select visibility from diary where id = :id")
                .setParameter("id", id).getSingleResult();
        assertThat(value).isEqualTo("PRIVATE");
    }

    private Member member(String name, Role role) {
        return em.persistAndFlush(Member.builder().name(name).role(role).email(name + "@example.test")
                .pwd("unused").phone(name).birth("2000-01-01").profile("profile.png").build());
    }
}
