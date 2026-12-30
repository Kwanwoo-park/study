package spring.study.aws.service;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Utilities;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import spring.study.aws.component.ImageDeletionWorker;
import spring.study.aws.entity.ImageDeletion;
import spring.study.board.entity.BoardImg;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.common.component.ImageFiles;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ImageS3ServiceTest {
    private final S3Client s3 = mock(S3Client.class);
    private final spring.study.aws.repository.ImageDeletionRepository jobs =
            mock(spring.study.aws.repository.ImageDeletionRepository.class);
    private final ImageS3Service service = new ImageS3Service(s3, jobs);

    @Test
    void paidPhotosOnlyStoreEncryptedBytesInTheImageBucket() throws Exception {
        ReflectionTestUtils.setField(service, "bucketName", "test-images");
        MockMultipartFile file = file("photo.jpg");
        String key = BoardImg.paidObjectKey(file.getOriginalFilename());
        BoardImg photo = service.uploadPaidPhoto(file, key);
        ArgumentCaptor<PutObjectRequest> put = ArgumentCaptor.forClass(PutObjectRequest.class);
        ArgumentCaptor<RequestBody> body = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3).putObject(put.capture(), body.capture());
        byte[] encrypted = body.getValue().contentStreamProvider().newStream().readAllBytes();
        assertThat(put.getValue().contentType()).isEqualTo("application/octet-stream");
        assertThat(encrypted).isNotEqualTo(file.getBytes());
        assertThat(photo.getPhotoKey()).hasSize(32);
        when(s3.getObjectAsBytes(any(GetObjectRequest.class))).thenAnswer(call ->
                ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), encrypted));
        assertThat(service.readPaidPhoto(photo)).isEqualTo(spring.study.common.component.PhotoPrivacy.clean(file));
        encrypted[encrypted.length - 1] ^= 1;
        assertThatThrownBy(() -> service.readPaidPhoto(photo)).isInstanceOf(IOException.class);
    }

    @Test
    void removesLocationMetadataWhileKeepingOrientationAndDecodablePixels() throws IOException {
        for (String type : List.of("jpg", "png", "gif")) {
            byte[] data = file("photo." + type).getBytes();
            int offset = switch (type) { case "jpg" -> 2; case "png" -> 33; default -> data.length - 1; };
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(data, 0, offset);
            switch (type) {
                case "jpg" -> out.writeBytes(new byte[]{-1,-31,0,37,69,120,105,102,0,0,
                        77,77,0,42,0,0,0,8,0,1,1,18,0,3,0,0,0,1,0,6,0,0,0,0,0,0,'G','P','S'});
                case "png" -> out.writeBytes(new byte[]{0,0,0,3,'t','E','X','t','G','P','S',0,0,0,0});
                case "gif" -> out.writeBytes(new byte[]{33,-2,3,'G','P','S',0});
            }
            out.write(data, offset, data.length - offset);
            byte[] clean = spring.study.common.component.PhotoPrivacy.clean(new MockMultipartFile("file", out.toByteArray()));
            assertThat(new String(clean, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("GPS");
            if (type.equals("jpg")) assertThat(clean).containsSubsequence(new byte[]{1,18,0,3,0,0,0,1,0,6});
            assertThat(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(clean)).getWidth()).isEqualTo(3);
        }
    }

    @Test
    void validatesTheCleanedPhotoBeforeUploadingAnyBatch() throws IOException {
        byte[] png = file("image.png").getBytes();
        byte[] noEnd = Arrays.copyOf(png, png.length - 12);
        var truncated = new MockMultipartFile("file", "image.png", "image/png", noEnd);
        assertThat(ImageFiles.checkPost(List.of(file("photo.jpg"), truncated))).isEqualTo(ImageFiles.Check.UNSUPPORTED);

        int metadata = (int) ImageFiles.MEMORY_LIMIT;
        ByteBuffer large = ByteBuffer.allocate(png.length + metadata + 12);
        large.put(png, 0, 33).putInt(metadata).putInt(0x74455874); // tEXt after IHDR
        large.position(large.position() + metadata + 4);
        large.put(png, 33, png.length - 33);
        var photo = new MockMultipartFile("file", "image.png", "image/png", large.array());
        assertThat(ImageFiles.supported(photo)).isTrue();
        stubUrls();
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(call -> {
            try (var stream = call.getArgument(1, RequestBody.class).contentStreamProvider().newStream()) {
                assertThat(stream.readAllBytes()).isEqualTo(png);
            }
            return PutObjectResponse.builder().build();
        });
        service.uploadImageToS3(photo, "photo.png");
        verify(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void singleAndBatchUploadsShareValidation() throws Exception {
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
        assertThat(ImageFiles.supported(new MockMultipartFile("file", "fake.jpg", "image/jpeg", new byte[]{1}))).isFalse();
        assertThat(ImageFiles.supported(new MockMultipartFile("file", "wrong.gif", "image/gif", file("x.png").getBytes()))).isFalse();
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
        ArgumentCaptor<ImageDeletion> queued = ArgumentCaptor.forClass(ImageDeletion.class);
        verify(jobs, times(3)).save(queued.capture());
        stubUrls();
        queued.getAllValues().forEach(job -> service.removeIfUnused(job.getLocation()));
        ArgumentCaptor<DeleteObjectRequest> requests = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3, times(3)).deleteObject(requests.capture());
        assertThat(requests.getAllValues()).extracting(DeleteObjectRequest::key)
                .containsExactly("board.jpg", "chat.png", "diary.gif");
    }

    @Test
    void workerLeavesSharedImagesAndRetriesStorageFailures() {
        stubUrls();
        ImageDeletionWorker worker = new ImageDeletionWorker(jobs, service);
        ImageDeletion shared = new ImageDeletion("shared.jpg");
        ImageDeletion failed = new ImageDeletion("retry.jpg");
        when(jobs.findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(any())).thenReturn(List.of(shared, failed));
        when(jobs.inUse(argThat(values -> values.contains("https://test-images.example.test/shared.jpg")))).thenReturn(true);
        doThrow(new IllegalStateException("storage unavailable")).when(s3).deleteObject(any(DeleteObjectRequest.class));
        worker.run();
        verify(s3).deleteObject(argThat((DeleteObjectRequest r) -> r.key().equals("retry.jpg")));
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
        verify(s3).deleteObject(argThat((DeleteObjectRequest r) -> r.key().equals("folder/other.jpg")));
    }

    private void stubUrls() {
        ReflectionTestUtils.setField(service, "bucketName", "test-images");
        S3Utilities urls = mock(S3Utilities.class);
        when(s3.utilities()).thenReturn(urls);
        when(urls.getUrl(any(GetUrlRequest.class))).thenAnswer(call ->
                new java.net.URL("https://test-images.example.test/" + call.getArgument(0, GetUrlRequest.class).key()));
    }

    private MockMultipartFile file(String name) {
        try {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            String format = name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
            BufferedImage image = new BufferedImage(3, 3, BufferedImage.TYPE_INT_RGB);
            javax.imageio.ImageIO.write(image, format, data);
            return new MockMultipartFile("file", name, "image/" + format, data.toByteArray());
        } catch (IOException failure) { throw new AssertionError(failure); }
    }
}
