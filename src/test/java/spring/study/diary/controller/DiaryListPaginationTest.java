package spring.study.diary.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.aws.service.ImageS3Service;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.diary.entity.Diary;
import spring.study.diary.facade.DiaryFacade;
import spring.study.diary.service.DiaryImageService;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({DiaryFacade.class, DiaryService.class, DiaryImageService.class})
class DiaryListPaginationTest {
    @Autowired private DiaryFacade facade;
    @Autowired private TestEntityManager em;
    @MockitoBean private ImageS3Service s3;

    @Test
    void initialPageAndFurtherRequestsReadAtMostThirtyDiaries() throws Exception {
        Member owner = em.persist(Member.builder().email("diary-owner@example.test").pwd("unused").name("writer")
                .role(Role.USER).phone("01012345678").birth("2000-01-01").profile("profile.png").build());
        LocalDateTime writtenAt = LocalDateTime.of(2026, 12, 1, 12, 0);
        for (int number = 1; number <= 61; number++) {
            String title = number == 1 ? "첫 일기" : "기록 " + number;
            Diary diary = em.persist(Diary.builder().member(owner).title(title).content("본문").build());
            diary.changeRegisterTime(writtenAt);
        }
        em.flush();
        em.clear();

        JwtManager jwtManager = mock(JwtManager.class);
        when(jwtManager.getLoginMember(any())).thenReturn(owner);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new DiaryViewController(facade, jwtManager),
                new DiaryApiController(facade, jwtManager, new CommonFacade())).build();

        mvc.perform(get("/diary/list")).andExpect(status().isOk())
                .andExpect(model().attribute("diaries", hasSize(30)))
                .andExpect(model().attribute("count", 61L))
                .andExpect(model().attribute("hasNext", true));
        mvc.perform(get("/api/diary/list").param("page", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diaries.length()").value(30))
                .andExpect(jsonPath("$.diaries[0].title").value("기록 31"))
                .andExpect(jsonPath("$.nextPage").value(2));
        mvc.perform(get("/api/diary/list").param("page", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diaries.length()").value(1))
                .andExpect(jsonPath("$.diaries[0].title").value("첫 일기"))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/diary/search").param("title", "기록")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diaries.length()").value(30))
                .andExpect(jsonPath("$.totalCount").value(60))
                .andExpect(jsonPath("$.nextPage").value(1));
        mvc.perform(get("/api/diary/search").param("title", "기록").param("page", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diaries.length()").value(30))
                .andExpect(jsonPath("$.hasNext").value(false));
    }
}
