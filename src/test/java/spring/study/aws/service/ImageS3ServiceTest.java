package spring.study.aws.service;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.DeleteObjectRequest;
import com.amazonaws.services.s3.model.GetObjectRequest;
import com.amazonaws.services.s3.model.PutObjectRequest;
import com.amazonaws.services.s3.model.S3Object;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import spring.study.board.entity.BoardImg;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.common.component.ImageFiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ImageS3ServiceTest {
    private final AmazonS3 s3 = mock(AmazonS3.class);
    private final spring.study.aws.repository.ImageDeletionRepository jobs =
            mock(spring.study.aws.repository.ImageDeletionRepository.class);
    private final ImageS3Service service = new ImageS3Service(s3, jobs);

    @Test
    void paidPhotosOnlyStoreEncryptedBytesInTheImageBucket() throws Exception {
        ReflectionTestUtils.setField(service, "bucketName", "test-images");
        var file = new MockMultipartFile("file", "photo.jpg", "image/jpeg", "fixture-photo".getBytes());
        var key = BoardImg.paidObjectKey(file.getOriginalFilename());
        var photo = service.uploadPaidPhoto(file, key);
        var put = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(put.capture());
        var encrypted = put.getValue().getInputStream().readAllBytes();
        assertThat(put.getValue().getMetadata().getContentType()).isEqualTo("application/octet-stream");
        assertThat(encrypted).isNotEqualTo(file.getBytes());
        assertThat(photo.getPhotoKey()).hasSize(32);
        when(s3.getObject(any(GetObjectRequest.class))).thenAnswer(call -> {
            var object = new S3Object();
            object.setObjectContent(new ByteArrayInputStream(encrypted));
            return object;
        });
        assertThat(service.readPaidPhoto(photo)).isEqualTo(file.getBytes());
        encrypted[encrypted.length - 1] ^= 1;
        assertThatThrownBy(() -> service.readPaidPhoto(photo)).isInstanceOf(IOException.class);
    }

    @Test
    void singleAndBatchUploadsShareValidation() {
        for (String name : List.of("photo.jpg", "photo.JPEG", "photo.png", "photo.gif")) {
            MockMultipartFile file = file(name);
            assertThat(ImageFiles.supported(file)).isTrue();
            assertThat(ImageFiles.check(List.of(file))).isEqualTo(ImageFiles.Check.OK);
        }
        for (String name : List.of("", "photo", "photo.", "photo.pdf")) {
            MockMultipartFile file = file(name);
            assertThat(ImageFiles.supported(file)).isFalse();
            assertThat(ImageFiles.check(List.of(file("valid.png"), file))).isEqualTo(ImageFiles.Check.UNSUPPORTED);
        }
        assertThat(ImageFiles.check(null)).isEqualTo(ImageFiles.Check.EMPTY);
        assertThat(ImageFiles.check(List.of())).isEqualTo(ImageFiles.Check.EMPTY);
        assertThat(ImageFiles.check(Collections.nCopies(10, file("photo.jpg")))).isEqualTo(ImageFiles.Check.OK);
        assertThat(ImageFiles.check(Collections.nCopies(11, file("photo.jpg")))).isEqualTo(ImageFiles.Check.TOO_MANY);
        verifyNoInteractions(s3);
    }

    @Test
    void allDeletesResolveStoredS3Key() {
        ReflectionTestUtils.setField(service, "bucketName", "test-images");
        service.deleteImage(spring.study.member.entity.Member.DEFAULT_PROFILE);

        service.deleteImage(List.of(BoardImg.builder().imgSrc("https://example.test/board.jpg").build()));
        service.deleteImg(List.of(ChatMessageImg.builder().imgSrc("https://example.test/chat.png").build()));
        service.deleteImgSrc(List.of("https://example.test/diary.gif"));

        verifyNoInteractions(s3);
        var queued = ArgumentCaptor.forClass(spring.study.aws.entity.ImageDeletion.class);
        verify(jobs, times(3)).save(queued.capture());
        stubUrls();
        queued.getAllValues().forEach(job -> service.removeIfUnused(job.getLocation()));
        ArgumentCaptor<DeleteObjectRequest> requests = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3, times(3)).deleteObject(requests.capture());
        assertThat(requests.getAllValues()).extracting(DeleteObjectRequest::getKey)
                .containsExactly("board.jpg", "chat.png", "diary.gif");
    }

    @Test
    void workerLeavesSharedImagesAndRetriesStorageFailures() {
        stubUrls();
        var worker = new spring.study.aws.component.ImageDeletionWorker(jobs, service);
        var shared = new spring.study.aws.entity.ImageDeletion("shared.jpg");
        var failed = new spring.study.aws.entity.ImageDeletion("retry.jpg");
        when(jobs.findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(any())).thenReturn(List.of(shared, failed));
        when(jobs.inUse(argThat(values -> values.contains("https://test-images.example.test/shared.jpg")))).thenReturn(true);
        doThrow(new IllegalStateException("storage unavailable")).when(s3).deleteObject(any(DeleteObjectRequest.class));
        worker.run();
        verify(s3).deleteObject(argThat((DeleteObjectRequest r) -> r.getKey().equals("retry.jpg")));
        verify(jobs).save(failed);
        assertThat(failed.getAttempts()).isOne();
        assertThat(failed.getDueAt()).isAfter(java.time.Instant.now());
    }

    @Test
    void urlJobChecksRawKeyIncludingFoldersAndEscaping() {
        stubUrls();
        when(jobs.inUse(argThat(values -> values.contains("folder/a +b.jpg")))).thenReturn(true);
        service.removeIfUnused("https://test-images.example.test/folder/a%20+b.jpg?version=2");
        verify(s3, never()).deleteObject(any(DeleteObjectRequest.class));
        service.removeIfUnused("https://s3.example.test/test-images/folder/other.jpg");
        verify(s3).deleteObject(argThat((DeleteObjectRequest r) -> r.getKey().equals("folder/other.jpg")));
    }

    private void stubUrls() {
        ReflectionTestUtils.setField(service, "bucketName", "test-images");
        when(s3.getUrl(eq("test-images"), anyString())).thenAnswer(call ->
                new java.net.URL("https://test-images.example.test/" + call.getArgument(1)));
    }

    private MockMultipartFile file(String name) {
        return new MockMultipartFile("file", name, "image/jpeg", new byte[]{1});
    }
}
