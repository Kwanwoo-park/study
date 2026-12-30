package spring.study.aws.service;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.encrypt.AesBytesEncryptor;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import spring.study.aws.component.MediaChunks;
import spring.study.aws.entity.ImageDeletion;
import spring.study.aws.repository.ImageDeletionRepository;
import spring.study.board.entity.BoardImg;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.common.component.ImageFiles;
import spring.study.common.component.PhotoPrivacy;
import spring.study.common.component.VideoFiles;

import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class ImageS3Service {
    private final S3Client s3;
    private final ImageDeletionRepository deletions;

    @Value("${cloud.aws.s3.bucketName}")
    private String bucketName;

    public String uploadImageToS3(MultipartFile image) throws IOException{
        String originName = image.getOriginalFilename();

        if (originName == null || originName.isBlank()) {
            throw new IOException("image original filename is empty");
        }

        String ext = StringUtils.getFilenameExtension(originName);

        if (ext == null || ext.isBlank()) {
            throw new IOException("image extension is empty");
        }

        return uploadImageToS3(image, UUID.randomUUID() + "." + ext.toLowerCase(Locale.ROOT));
    }

    public String uploadImageToS3(MultipartFile image, String objectKey) throws IOException {
        String ext = StringUtils.getFilenameExtension(objectKey);
        if (ext == null || ext.isBlank()) throw new IOException("image extension is empty");
        String type = "jpg".equalsIgnoreCase(ext) ? "jpeg" : ext.toLowerCase(Locale.ROOT);
        PutObjectRequest request = PutObjectRequest.builder().bucket(bucketName)
                .key(objectKey).contentType("image/" + type).build();
        if (image.getSize() <= ImageFiles.MEMORY_LIMIT) {
            s3.putObject(request, RequestBody.fromBytes(PhotoPrivacy.clean(image)));
        } else {
            PhotoPrivacy.withCleanFile(image, path -> s3.putObject(request, RequestBody.fromFile(path)));
        }
        return imageUrl(objectKey);
    }

    public String imageUrl(String objectKey) {
        return s3.utilities().getUrl(GetUrlRequest.builder().bucket(bucketName).key(objectKey).build()).toString();
    }

    // The visibility of a post can change after publication. Never publish a raw video URL.
    public BoardImg uploadVideo(MultipartFile file, String objectKey) throws IOException {
        BoardImg video = protectedItem(objectKey);
        try (InputStream input = VideoFiles.clean(file)) {
            uploadEncrypted(video, input, file.getSize());
        }
        return video;
    }

    private BoardImg protectedItem(String objectKey) {
        BoardImg item = BoardImg.builder().imgSrc(objectKey).build();
        item.setPhotoKey(KeyGenerators.secureRandom(32).generateKey());
        return item;
    }

    private PutObjectRequest privateUpload(String key) {
        return PutObjectRequest.builder().bucket(bucketName).key(key)
                .contentType("application/octet-stream").cacheControl("no-store").build();
    }

    private void uploadEncrypted(BoardImg item, InputStream input, long size) throws IOException {
        Path staged = Files.createTempFile("board-media-", ".enc");
        try {
            try (OutputStream output = Files.newOutputStream(staged)) {
                MediaChunks.encrypt(input, output, item.getPhotoKey(), size);
            }
            s3.putObject(privateUpload(item.getImgSrc()), RequestBody.fromFile(staged));
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    // The ordinary image bucket can be public. Only the encrypted bytes go to S3.
    public BoardImg uploadPaidPhoto(MultipartFile image, String objectKey) throws IOException {
        BoardImg photo = protectedItem(objectKey);
        if (photo.isChunkedPhoto()) {
            return PhotoPrivacy.withCleanFile(image, path -> {
                try (InputStream input = Files.newInputStream(path)) {
                    uploadEncrypted(photo, input, Files.size(path));
                }
                return photo;
            });
        }
        byte[] encrypted = photoCipher(photo.getPhotoKey()).encrypt(PhotoPrivacy.clean(image));
        s3.putObject(privateUpload(objectKey), RequestBody.fromBytes(encrypted));
        return photo;
    }

    public void streamPhoto(BoardImg photo, OutputStream output) throws IOException {
        if (!photo.isChunkedPhoto()) throw new IOException("사진 형식이 올바르지 않습니다.");
        streamMedia(photo, null, output);
    }

    public void streamVideo(BoardImg video, long start, long end, OutputStream output) throws IOException {
        streamMedia(video, new VideoRange(video.videoSize(), start, end), output);
    }

    private record VideoRange(long size, long start, long end) {}

    private void streamMedia(BoardImg item, VideoRange range, OutputStream output) throws IOException {
        byte[] key = item.getPhotoKey();
        if (key == null || key.length != 32) throw new IOException("첨부 파일을 열 수 없습니다.");
        var request = GetObjectRequest.builder().bucket(bucketName).key(item.getImgSrc());
        if (range != null) request.range(MediaChunks.storedRange(range.size(), range.start(), range.end()));
        try (var input = s3.getObject(request.build())) {
            try {
                if (range != null) {
                    MediaChunks.decrypt(input, output, key, range.size(), range.start(), range.end());
                } else {
                    long size = MediaChunks.plainLength(input.response().contentLength());
                    MediaChunks.decrypt(input, output, key, size, 0, size - 1);
                }
            } catch (IOException | RuntimeException failure) {
                // Seeking or closing the player should not drain the rest of the object from S3.
                input.abort();
                throw failure;
            }
        }
    }

    public byte[] readPaidPhoto(BoardImg photo) throws IOException {
        byte[] key = photo.getPhotoKey();
        if (key == null || key.length != 32) throw new IOException("Missing photo key");
        byte[] encrypted = readImage(photo.getImgSrc());
        try {
            return photoCipher(key).decrypt(encrypted);
        } catch (IllegalStateException | IllegalArgumentException failure) {
            throw new IOException("Unreadable photo", failure);
        }
    }

    private AesBytesEncryptor photoCipher(byte[] key) {
        return new AesBytesEncryptor(new SecretKeySpec(key, "AES"), KeyGenerators.secureRandom(12),
                AesBytesEncryptor.CipherAlgorithm.GCM);
    }

    public byte[] readImage(String name) throws IOException {
        return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucketName).key(name).build()).asByteArray();
    }

    public void deleteImg(List<ChatMessageImg> list) {
        list.forEach(image -> deleteImage(image.getImgSrc()));
    }

    public void deleteImage(List<BoardImg> list) {
        list.forEach(image -> deleteImage(image.getImgSrc()));
    }

    public void deleteImage(String name) {
        if (name == null || name.isBlank() || name.startsWith("/img/")) return;
        deletions.save(new ImageDeletion(name));
    }

    public void removeIfUnused(String location) {
        String key = objectKey(location);
        if (key.isBlank()) return;
        // Upload cleanup queues keys, while existing rows and older jobs can contain full URLs.
        HashSet<String> locations = new HashSet<>();
        locations.add(location);
        locations.add(key);
        locations.add(imageUrl(key));
        if (deletions.inUse(locations)) return;
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(key).build());
    }

    private String objectKey(String location) {
        if (!location.startsWith("https://") && !location.startsWith("http://")) return location;
        URI url = URI.create(location);
        String path = url.getPath();
        if (path == null || path.isEmpty()) return "";
        String key = path.substring(1);
        // Path-style S3 URLs include the bucket before the actual key.
        if (key.startsWith(bucketName + "/") && !url.getHost().startsWith(bucketName + ".")) {
            return key.substring(bucketName.length() + 1);
        }
        return key;
    }

    public void deleteImgSrc(List<String> list) {
        list.forEach(this::deleteImage);
    }
}
