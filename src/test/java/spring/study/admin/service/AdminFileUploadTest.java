package spring.study.admin.service;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.exception.SdkClientException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.exception.BusinessStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import spring.study.admin.entity.AdminFile;
import spring.study.admin.component.AdminFileMetadata;
import spring.study.admin.component.AdminFileStorage;
import spring.study.admin.repository.AdminFileRepository;

import java.time.LocalDateTime;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "admin.files.s3.bucket=private-test-bucket"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({AdminFileMetadata.class, AdminFileStorage.class, AdminFileService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AdminFileUploadTest {
    private static final String BUCKET = "private-test-bucket";
    private static final String ID = "d0b3808b-6be3-44c1-80cf-ef639895ed9d";
    @Autowired AdminFileRepository repository;
    @MockitoBean S3Client s3;
    @Autowired AdminFileService service;
    private final MockMultipartFile file = new MockMultipartFile("file", "test.txt", "text/plain", new byte[]{1, 2});

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        when(s3.getPublicAccessBlock(any(GetPublicAccessBlockRequest.class))).thenReturn(GetPublicAccessBlockResponse.builder()
                .publicAccessBlockConfiguration(PublicAccessBlockConfiguration.builder().blockPublicAcls(true).ignorePublicAcls(true)
                        .blockPublicPolicy(true).restrictPublicBuckets(true).build()).build());
        when(s3.getBucketVersioning(any(GetBucketVersioningRequest.class))).thenReturn(GetBucketVersioningResponse.builder()
                .status(BucketVersioningStatus.ENABLED).build());
        var uploaded = PutObjectResponse.builder().versionId("new-version").build();
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return uploaded;
        });
    }

    @Test
    void pinsPreVersioningObjectBeforeUploadingAndVerifiesBucketOnce() {
        existingFile(null);
        when(s3.headObject(HeadObjectRequest.builder().bucket(BUCKET).key("admin-files/" + ID).build())).thenReturn(HeadObjectResponse.builder().build());
        doAnswer(call -> {
            assertThat(repository.findById(ID).orElseThrow().getS3VersionId()).isEqualTo("null");
            throw SdkClientException.create("upload failed");
        }).when(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));

        assertThatThrownBy(() -> service.upload(file, 7L)).isInstanceOf(SdkClientException.class);
        verify(s3).getPublicAccessBlock(any(GetPublicAccessBlockRequest.class));
        verify(s3).getBucketVersioning(GetBucketVersioningRequest.builder().bucket(BUCKET).build());
        verify(s3, never()).deleteObject(any(DeleteObjectRequest.class));
        assertThat(repository.findById(ID).orElseThrow().getS3VersionId()).isEqualTo("null");
    }

    @Test
    void rollbackOfAStaleUploadKeepsTheWinningVersion() {
        existingFile("old-version");
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            var winner = repository.findById(ID).orElseThrow();
            winner.pinVersion("winning-version");
            repository.saveAndFlush(winner);
            return PutObjectResponse.builder().versionId("new-version").build();
        }).when(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
        assertThatThrownBy(() -> service.upload(file, 7L)).isInstanceOf(BusinessStateException.class);
        verify(s3).deleteObject(DeleteObjectRequest.builder().bucket(BUCKET).key("admin-files/" + ID).versionId("new-version").build());
        verify(s3, never()).deleteObject(org.mockito.ArgumentMatchers.argThat((DeleteObjectRequest d) -> "winning-version".equals(d.versionId())));
        verify(s3, never()).deleteObject(org.mockito.ArgumentMatchers.argThat((DeleteObjectRequest d) -> d.versionId() == null));
        assertThat(repository.findById(ID).orElseThrow().getS3VersionId()).isEqualTo("winning-version");
    }

    @Test
    void matchingFilenameReusesTheUuidAndUpdatesMetadata() {
        AdminFile stored = existingFile("old-version");
        LocalDateTime createdAt = stored.getCreatedAt();

        assertThat(service.upload(file, 8L).id()).isEqualTo(ID);

        stored = repository.findById(ID).orElseThrow();
        assertThat(stored.getSize()).isEqualTo(2);
        assertThat(stored.getUploadedBy()).isEqualTo(8L);
        assertThat(stored.getS3VersionId()).isEqualTo("new-version");
        assertThat(stored.getCreatedAt()).isEqualTo(createdAt);
        ArgumentCaptor<PutObjectRequest> request = org.mockito.ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getValue().key()).isEqualTo("admin-files/" + ID);
        verify(s3, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void missingUploadResponseNeverDeletesTheExistingKey() {
        existingFile("old-version");
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenThrow(SdkClientException.create("response lost"));

        assertThatThrownBy(() -> service.upload(file, 7L)).isInstanceOf(SdkClientException.class);

        verify(s3, never()).deleteObject(any(DeleteObjectRequest.class));
        verify(s3, never()).deleteObject(org.mockito.ArgumentMatchers.argThat((DeleteObjectRequest d) -> d.versionId() == null));
        assertThat(repository.findById(ID).orElseThrow().getS3VersionId()).isEqualTo("old-version");
    }

    private AdminFile existingFile(String versionId) {
        AdminFile stored = new AdminFile(ID, "test.txt", 1, 7L);
        stored.pinVersion(versionId);
        repository.saveAndFlush(stored);
        return repository.findById(ID).orElseThrow();
    }
}
