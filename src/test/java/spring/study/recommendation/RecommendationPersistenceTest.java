package spring.study.recommendation;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.service.RecommendationService;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import(RecommendationService.class)
class RecommendationPersistenceTest {
    @Autowired RecommendationService recommendations;
    @Autowired EntityManager em;

    @Test
    void replacesOneSavedVideoAndCanClearItTwice() {
        assertThat(recommendations.current()).isEmpty();
        var first = VideoLink.parse("https://vimeo.com/12345678").orElseThrow();
        var second = VideoLink.parse("https://cdn.example.test/clip.webm").orElseThrow();

        recommendations.replace(first);
        reload();
        assertThat(recommendations.current()).contains(first);

        recommendations.replace(second);
        reload();
        assertThat(recommendations.current()).contains(second);
        assertThat(em.createQuery("select count(v) from RecommendedVideo v", Long.class).getSingleResult()).isOne();

        recommendations.clear();
        reload();
        recommendations.clear();
        assertThat(recommendations.current()).isEmpty();
    }

    private void reload() {
        em.flush();
        em.clear();
    }
}
