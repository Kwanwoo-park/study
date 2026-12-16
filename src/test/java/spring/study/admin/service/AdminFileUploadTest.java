package spring.study.admin.service;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.AmazonClientException;
import com.amazonaws.services.s3.model.*;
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
    @MockitoBean AmazonS3 s3;
    @Autowired AdminFileService service;
    private final MockMultipartFile file = new MockMultipartFile("file", "test.txt", "text/plain", new byte[]{1, 2});

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        when(s3.getPublicAccessBlock(any())).thenReturn(new GetPublicAccessBlockResult()
                .withPublicAccessBlockConfiguration(new PublicAccessBlockConfiguration()
                        .withBlockPublicAcls(true).withIgnorePublicAcls(true)
                        .withBlockPublicPolicy(true).withRestrictPublicBuckets(true)));
        when(s3.getBucketVersioningConfiguration(BUCKET)).thenReturn(new BucketVersioningConfiguration("Enabled"));
        PutObjectResult uploaded = new PutObjectResult();
        uploaded.setVersionId("new-version");
        when(s3.putObject(any(PutObjectRequest.class))).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return uploaded;
        });
    }

    @Test
    void pinsPreVersioningObjectBeforeUploadingAndVerifiesBucketOnce() {
        existingFile(null);
        when(s3.getObjectMetadata(BUCKET, "admin-files/" + ID)).thenReturn(new ObjectMetadata());
        doAnswer(call -> {
            assertThat(repository.findById(ID).orElseThrow().getS3VersionId()).isEqualTo("null");
            throw new AmazonClientException("upload failed");
        }).when(s3).putObject(any(PutObjectRequest.class));

        assertThatThrownBy(() -> service.upload(file, 7L)).isInstanceOf(AmazonClientException.class);
        verify(s3).getPublicAccessBlock(any());
        verify(s3).getBucketVersioningConfiguration(BUCKET);
        verify(s3, never()).deleteVersion(anyString(), anyString(), anyString());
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
            PutObjectResult result = new PutObjectResult();
            result.setVersionId("new-version");
            return result;
        }).when(s3).putObject(any(PutObjectRequest.class));
        assertThatThrownBy(() -> service.upload(file, 7L)).isInstanceOf(BusinessStateException.class);
        verify(s3).deleteVersion(BUCKET, "admin-files/" + ID, "new-version");
        verify(s3, never()).deleteVersion(anyString(), anyString(), eq("winning-version"));
        verify(s3, never()).deleteObject(anyString(), anyString());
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
        verify(s3).putObject(request.capture());
        assertThat(request.getValue().getKey()).isEqualTo("admin-files/" + ID);
        verify(s3, never()).deleteVersion(anyString(), anyString(), anyString());
    }

    @Test
    void missingUploadResponseNeverDeletesTheExistingKey() {
        existingFile("old-version");
        when(s3.putObject(any(PutObjectRequest.class))).thenThrow(new AmazonClientException("response lost"));

        assertThatThrownBy(() -> service.upload(file, 7L)).isInstanceOf(AmazonClientException.class);

        verify(s3, never()).deleteVersion(anyString(), anyString(), anyString());
        verify(s3, never()).deleteObject(anyString(), anyString());
        assertThat(repository.findById(ID).orElseThrow().getS3VersionId()).isEqualTo("old-version");
    }

    private AdminFile existingFile(String versionId) {
        AdminFile stored = new AdminFile(ID, "test.txt", 1, 7L);
        stored.pinVersion(versionId);
        repository.saveAndFlush(stored);
        return repository.findById(ID).orElseThrow();
    }
}
