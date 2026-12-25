package spring.study.diary.facade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import spring.study.aws.service.ImageS3Service;
import spring.study.diary.dto.DiaryImageRequestDto;
import spring.study.diary.dto.DiaryRequestDto;
import spring.study.diary.dto.DiaryResponseDto;
import spring.study.diary.entity.DiaryImage;
import spring.study.diary.repository.DiaryImageRepository;
import spring.study.diary.repository.DiaryRepository;
import spring.study.diary.service.DiaryImageService;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "cloud.aws.s3.bucketName=test"}, showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({ImageS3Service.class, DiaryFacade.class, DiaryService.class, DiaryImageService.class})
class DiaryImagePersistenceTest {
    @Autowired private DiaryFacade facade;
    @Autowired private DiaryRepository diaryRepository;
    @Autowired private DiaryImageRepository images;
    @Autowired private TestEntityManager em;
    @Autowired private spring.study.aws.repository.ImageDeletionRepository jobs;
    @Autowired private ImageS3Service storage;
    @MockitoBean private software.amazon.awssdk.services.s3.S3Client s3;
    private Member member;

    @BeforeEach
    void setUp() {
        member = em.persistAndFlush(Member.builder().email("diary@example.test").pwd("unused").name("writer")
                .role(Role.USER).phone("01012345678").birth("2000-01-01").profile("profile.png").build());
    }

    @Test
    void queuedKeysAndUrlsRespectLiveReferencesInBothDirections() throws Exception {
        var url = new java.net.URL("https://test.example.test/folder/a%20b.png");
        var key = "folder/a b.png";
        var worker = new spring.study.aws.component.ImageDeletionWorker(jobs, storage);
        // The database can round the creation timestamp up to the next microsecond.
        var urls = org.mockito.Mockito.mock(software.amazon.awssdk.services.s3.S3Utilities.class);
        org.mockito.Mockito.when(s3.utilities()).thenReturn(urls);
        org.mockito.Mockito.when(urls.getUrl(org.mockito.ArgumentMatchers.argThat(
                (software.amazon.awssdk.services.s3.model.GetUrlRequest request) ->
                        request.bucket().equals("test") && request.key().equals(key)))).thenReturn(url);
        create(url.toString());
        storage.deleteImage(key);
        em.flush();
        worker.runDue(java.time.Instant.now().plusSeconds(1));
        assertThat(jobs.count()).isZero();
        images.deleteAll();
        create(key);
        storage.deleteImage(url.toString());
        em.flush();
        worker.runDue(java.time.Instant.now().plusSeconds(1));
        assertThat(jobs.count()).isZero();
        org.mockito.Mockito.verify(s3, org.mockito.Mockito.never())
                .deleteObject(org.mockito.ArgumentMatchers.any(software.amazon.awssdk.services.s3.model.DeleteObjectRequest.class));
    }

    @Test
    void omittedImagesArePreservedWhileAnEmptyListDeletesAllImages() {
        DiaryResponseDto created = create("keep.png");
        em.flush();
        Long imageId = images.findAll().get(0).getId();
        DiaryRequestDto unchanged = request(created.getId());
        unchanged.setImages(null);

        facade.update(unchanged, member);
        em.flush();
        assertThat(images.findAll()).extracting(DiaryImage::getId).containsExactly(imageId);

        facade.update(request(created.getId()), member);
        em.flush();
        em.clear();
        assertThat(images.count()).isZero();
        assertThat(diaryRepository.existsById(created.getId())).isTrue();
    }

    @Test
    void diaryDeletionRemovesImagesFirstAndDoesNotViolateTheForeignKey() {
        DiaryResponseDto created = create("remove.png");

        facade.delete(created.getId(), member);
        em.flush();
        em.clear();

        assertThat(diaryRepository.existsById(created.getId())).isFalse();
        assertThat(images.count()).isZero();
    }

    private DiaryResponseDto create(String... urls) {
        Map<?, ?> body = (Map<?, ?>) facade.create(request(null, urls), member).getBody();
        return (DiaryResponseDto) body.get("diary");
    }

    private DiaryRequestDto request(Long id, String... urls) {
        return DiaryRequestDto.builder().id(id).title("제목").content("본문")
                .images(java.util.Arrays.stream(urls).map(url -> DiaryImageRequestDto.builder().imageUrl(url).build()).toList())
                .build();
    }

    @Test
    @org.springframework.test.annotation.DirtiesContext
    void rollbackKeepsTheImageAndDiscardsTheDeletionJob() {
        var diary = create("fixture.png");
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        org.springframework.test.context.transaction.TestTransaction.start();
        facade.delete(diary.getId(), member);
        em.flush();
        assertThat(images.count()).isZero();
        assertThat(jobs.count()).isOne();
        org.springframework.test.context.transaction.TestTransaction.flagForRollback();
        org.springframework.test.context.transaction.TestTransaction.end();
        assertThat(diaryRepository.existsById(diary.getId())).isTrue();
        assertThat(images.findAll()).extracting(DiaryImage::getImageUrl).containsExactly("fixture.png");
        assertThat(jobs.count()).isZero();
        org.mockito.Mockito.verifyNoInteractions(s3);
    }
}
