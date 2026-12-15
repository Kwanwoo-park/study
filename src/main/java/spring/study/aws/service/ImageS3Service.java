package spring.study.aws.service;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.*;
import com.amazonaws.util.IOUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import spring.study.board.entity.BoardImg;
import spring.study.chat.entity.ChatMessageImg;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class ImageS3Service {
    private final AmazonS3 amazonS3;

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
        if (name == null || name.isBlank()) return;
        String[] splitString = name.split("/");
        String fileName = splitString[splitString.length-1];

        if (amazonS3.doesObjectExist(bucketName, fileName))
            amazonS3.deleteObject(new DeleteObjectRequest(bucketName, fileName));
    }

    public void deleteImgSrc(List<String> list) {
        list.forEach(this::deleteImage);
    }
}
