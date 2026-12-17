package spring.study.recommendation;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.service.RecommendationService;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static spring.study.recommendation.service.RecommendationService.SaveResult.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import(RecommendationService.class)
class RecommendationPersistenceTest {
    @Autowired RecommendationService recommendations;
    @Autowired EntityManager em;
    @MockitoBean RedisTemplate<String, String> redisTemplate;
    @MockitoBean ValueOperations<String, String> viewKeys;

    @Test
    void durationSurvivesReloadAndCanBeClearedWhenReplacingTheSource() {
        var link = VideoLink.parse("https://vimeo.com/123").orElseThrow();
        recommendations.save(new VideoItem(null, "긴 영상", link, null, 0, 3600));
        reload();
        var original = recommendations.list(0).getContent().get(0);
        assertThat(original.duration()).isEqualTo("1:00:00");
        recommendations.save(new VideoItem(original.id(), "수정", link, null, 0, 59));
        reload();
        assertThat(recommendations.find(original.id()).orElseThrow().duration()).isEqualTo("0:59");
        recommendations.save(video(original.id(), "https://vimeo.com/456", "새 영상"));
        reload();
        assertThat(recommendations.find(original.id()).orElseThrow().duration()).isEmpty();
    }

    @Test
    void savedVideoIsPrivateAndSavingDoesNotCountAsPlayback() {
        var owner = spring.study.member.entity.Member.builder().email("watch@example.test").pwd("unused")
                .name("tester").role(spring.study.member.entity.Role.USER).phone("01090000000")
                .birth("2000-01-01").profile("avatar.png").build();
        em.persist(owner);
        recommendations.save(video(null, "https://vimeo.com/12345", "다시 볼 영상"));
        int id = recommendations.list(0).getContent().get(0).id();
        assertThat(recommendations.setSaved(owner.getId(), id, true)).isTrue();
        assertThat(recommendations.setSaved(owner.getId(), id, true)).isTrue();
        reload();
        assertThat(recommendations.saved(owner.getId(), 0)).extracting(VideoItem::viewCount).containsExactly(0L);
        assertThat(recommendations.saved(owner.getId() + 1, 0)).isEmpty();
        recommendations.setSaved(owner.getId(), id, false);
        assertThat(recommendations.saved(owner.getId(), 0)).isEmpty();
    }

    @Test
    void viewsArePerVideoAndMemberAndSurviveEditing() {
        recommendations.save(video(null, "https://vimeo.com/123", "처음"));
        recommendations.save(video(null, "https://vimeo.com/456", "다음"));
        var list = recommendations.list(0).getContent();
        int id = list.get(0).id();
        when(redisTemplate.opsForValue()).thenReturn(viewKeys);
        String key = "recommendation:view:" + id + ":";
        when(viewKeys.setIfAbsent(key + 7, "1", Duration.ofSeconds(30))).thenReturn(true, false, true);
        when(viewKeys.setIfAbsent(key + 8, "1", Duration.ofSeconds(30))).thenReturn(true);
        assertThat(recommendations.recordView(id, 7)).contains(1L);
        assertThat(recommendations.recordView(id, 7)).contains(1L);
        assertThat(recommendations.recordView(id, 8)).contains(2L);
        assertThat(recommendations.recordView(id, 7)).contains(3L);
        recommendations.save(video(id, "https://vimeo.com/456", "수정"));
        reload();
        assertThat(recommendations.list(0)).extracting(VideoItem::viewCount).containsExactly(3L, 0L);
        recommendations.remove(id);
        reload();
        assertThat(recommendations.recordView(id, 7)).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentMemberViewsAreNotLost() {
        when(redisTemplate.opsForValue()).thenReturn(viewKeys);
        when(viewKeys.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(30)))).thenReturn(true);
        recommendations.save(video(null, "https://vimeo.com/12345", "여러 회원이 본 영상"));
        int id = recommendations.list(0).getContent().get(0).id();
        try {
            var views = IntStream.rangeClosed(1, 8)
                    .mapToObj(member -> CompletableFuture.runAsync(() -> recommendations.recordView(id, member)))
                    .toArray(CompletableFuture[]::new);
            CompletableFuture.allOf(views).join();
            assertThat(recommendations.find(id).orElseThrow().viewCount()).isEqualTo(8);
        } finally {
            recommendations.remove(id);
        }
    }

    @Test
    void additionsPreservePreviousVideosAndUpdatesAndDeletesOnlyAffectTheirTarget() {
        assertThat(recommendations.list(0)).isEmpty();
        var first = video(null, "https://vimeo.com/12345678", "첫 영상");
        var second = video(null, "https://youtu.be/M7lc1UVf-VE", "다음 영상");
        assertThat(recommendations.save(first)).isEqualTo(SAVED);
        assertThat(recommendations.save(second)).isEqualTo(SAVED);
        reload();
        var items = recommendations.list(0).getContent();
        assertThat(items).extracting(VideoItem::title).containsExactly("다음 영상", "첫 영상");
        int older = items.get(1).id();
        int newer = items.get(0).id();
        String duplicate = "https://youtube.com/shorts/M7lc1UVf-VE?si=123";
        assertThat(recommendations.save(video(null, duplicate, "중복"))).isEqualTo(DUPLICATE);
        assertThat(recommendations.save(video(older, duplicate, "중복"))).isEqualTo(DUPLICATE);
        var edit = new VideoItem(older, "수정", VideoLink.parse("https://example.test/clip.mp4").orElseThrow(),
                "https://example.test/thumb.jpg");
        assertThat(recommendations.save(edit)).isEqualTo(SAVED);
        reload();
        assertThat(recommendations.find(older)).contains(edit);
        assertThat(recommendations.find(newer)).contains(items.get(0));
        assertThat(recommendations.remove(older)).isTrue();
        reload();
        assertThat(recommendations.remove(older)).isFalse();
        assertThat(recommendations.save(edit)).isEqualTo(MISSING);
        assertThat(recommendations.list(0)).containsExactly(items.get(0));
    }

    @Test
    void olderPagesDoNotRepeatNewerVideosAndFallBackWhenTheLastItemGoesAway() {
        for (int i = 1; i <= 13; i++) {
            recommendations.save(video(null, "https://vimeo.com/" + i, "영상 " + i));
        }
        reload();
        var newest = recommendations.list(-1);
        var oldest = recommendations.list(1);
        assertThat(newest.getNumberOfElements()).isEqualTo(12);
        assertThat(newest.getContent().get(0).title()).isEqualTo("영상 13");
        assertThat(oldest).extracting(VideoItem::title).containsExactly("영상 1");
        recommendations.remove(oldest.getContent().get(0).id());
        assertThat(recommendations.list(1).getNumber()).isZero();
    }

    private VideoItem video(Integer id, String url, String title) {
        return new VideoItem(id, title, VideoLink.parse(url).orElseThrow(), null);
    }

    private void reload() {
        em.flush();
        em.clear();
    }
}
