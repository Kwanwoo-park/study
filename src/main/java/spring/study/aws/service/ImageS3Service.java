package spring.study.aws.service;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.*;
import com.amazonaws.util.IOUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.encrypt.AesBytesEncryptor;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import spring.study.aws.entity.ImageDeletion;
import spring.study.aws.repository.ImageDeletionRepository;
import spring.study.board.entity.BoardImg;
import spring.study.chat.entity.ChatMessageImg;

import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class ImageS3Service {
    private final AmazonS3 amazonS3;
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

        return uploadImageToS3(image, UUID.randomUUID() + originName);
    }

    public String uploadImageToS3(MultipartFile image, String objectKey) throws IOException {
        String ext = StringUtils.getFilenameExtension(objectKey);
        if (ext == null || ext.isBlank()) throw new IOException("image extension is empty");
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentType("image/" + ext.toLowerCase(Locale.ROOT));
        metadata.setContentLength(image.getSize());

        try (InputStream stream = image.getInputStream()) {
            amazonS3.putObject(new PutObjectRequest(bucketName, objectKey, stream, metadata));
        }

        return imageUrl(objectKey);
    }

    public String imageUrl(String objectKey) {
        return amazonS3.getUrl(bucketName, objectKey).toString();
    }

    // The ordinary image bucket can be public. Only the encrypted bytes go to S3.
    public BoardImg uploadPaidPhoto(MultipartFile image, String objectKey) throws IOException {
        byte[] key = KeyGenerators.secureRandom(32).generateKey();
        byte[] encrypted = photoCipher(key).encrypt(image.getBytes());
        var metadata = new ObjectMetadata();
        metadata.setContentType("application/octet-stream");
        metadata.setContentLength(encrypted.length);
        metadata.setCacheControl("no-store");
        try (var input = new ByteArrayInputStream(encrypted)) {
            amazonS3.putObject(new PutObjectRequest(bucketName, objectKey, input, metadata));
        }
        BoardImg photo = BoardImg.builder().imgSrc(objectKey).build();
        photo.setPhotoKey(key);
        return photo;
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
        try (S3Object object = amazonS3.getObject(new GetObjectRequest(bucketName, name));
             S3ObjectInputStream stream = object.getObjectContent()) {
            return IOUtils.toByteArray(stream);
        }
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
        var locations = new HashSet<String>();
        locations.add(location);
        locations.add(key);
        locations.add(imageUrl(key));
        if (deletions.inUse(locations)) return;
        amazonS3.deleteObject(new DeleteObjectRequest(bucketName, key));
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
