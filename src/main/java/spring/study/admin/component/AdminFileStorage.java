package spring.study.admin.component;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminFileStorage {
    private static final String PREFIX = "admin-files/";
    private final S3Client s3;

    @Value("${admin.files.s3.bucket:}")
    private String bucket;

    public void verifyUploadBucket() {
        requirePrivateBucket();
        requireVersioning();
    }

    public String currentVersion(String id) {
        try {
            String version = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(objectKey(id)).build()).versionId();
            // Objects created before S3 versioning have the literal "null" version.
            return version == null ? "null" : version;
        } catch (SdkException error) {
            log.error("관리자 파일의 기존 S3 버전 확인 실패: id={}", id, error);
            throw unavailable("기존 파일의 S3 버전과 읽기 권한을 확인해 주세요");
        }
    }

    public String put(String id, String filename, MultipartFile file) {
        PutObjectRequest request = PutObjectRequest.builder().bucket(bucket).key(objectKey(id))
                .contentType(MediaType.APPLICATION_OCTET_STREAM_VALUE).cacheControl("no-store")
                .contentDisposition(ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .build();
        String version = null;
        try (InputStream input = file.getInputStream()) {
            version = s3.putObject(request, RequestBody.fromInputStream(input, file.getSize())).versionId();
        } catch (IOException error) {
            removeFailedUpload(id, version);
            throw new IllegalStateException("업로드 파일을 읽지 못했습니다", error);
        } catch (RuntimeException failure) {
            removeFailedUpload(id, version);
            throw failure;
        }
        if (!isNewVersion(version))
            throw unavailable("새 파일의 S3 버전 ID를 확인하지 못했습니다. 버킷 버전 관리를 확인해 주세요");
        return version;
    }

    public InputStreamResource open(String id, String version) {
        requirePrivateBucket();
        GetObjectRequest request = GetObjectRequest.builder().bucket(bucket).key(objectKey(id)).versionId(version).build();
        try {
            return new InputStreamResource(s3.getObject(request));
        } catch (S3Exception error) {
            if (error.statusCode() == 404) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "파일을 찾을 수 없습니다");
            }
            log.error("관리자 파일 S3 다운로드 실패: id={}", id, error);
            throw unavailable("S3에서 파일을 가져오지 못했습니다");
        } catch (SdkException error) {
            log.error("관리자 파일 S3 연결 실패: id={}", id, error);
            throw unavailable("S3에 연결하지 못했습니다");
        }
    }

    private String objectKey(String id) {
        return PREFIX + id;
    }

    private void requirePrivateBucket() {
        if (bucket.isBlank())
            throw unavailable("관리자 파일용 비공개 S3 버킷(admin.files.s3.bucket)을 설정해 주세요");

        try {
            PublicAccessBlockConfiguration config = s3.getPublicAccessBlock(
                    GetPublicAccessBlockRequest.builder().bucket(bucket).build())
                    .publicAccessBlockConfiguration();
            if (config == null || !Boolean.TRUE.equals(config.blockPublicAcls()) || !Boolean.TRUE.equals(config.ignorePublicAcls())
                    || !Boolean.TRUE.equals(config.blockPublicPolicy()) || !Boolean.TRUE.equals(config.restrictPublicBuckets())) {
                throw unavailable("관리자 파일용 S3 버킷의 퍼블릭 액세스 차단 4개 항목을 모두 켜 주세요");
            }
        } catch (SdkException error) {
            log.error("관리자 S3 비공개 설정 확인 실패: bucket={}", bucket, error);
            throw unavailable("S3 비공개 설정과 GetBucketPublicAccessBlock 권한을 확인해 주세요");
        }
    }

    private void requireVersioning() {
        try {
            if (s3.getBucketVersioning(GetBucketVersioningRequest.builder().bucket(bucket).build()).status() != BucketVersioningStatus.ENABLED) {
                throw unavailable("관리자 파일용 S3 버킷의 버전 관리를 활성화해 주세요");
            }
        } catch (SdkException error) {
            log.error("관리자 S3 버전 관리 설정 확인 실패: bucket={}", bucket, error);
            throw unavailable("S3 버전 관리 설정과 GetBucketVersioning 권한을 확인해 주세요");
        }
    }

    public void removeFailedUpload(String id, String versionId) {
        // Never delete by key: it could hide an existing file or delete another upload.
        if (!isNewVersion(versionId))
            return;

        String key = objectKey(id);

        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).versionId(versionId).build());
        } catch (SdkException error) {
            log.error("실패한 관리자 S3 버전 정리 필요: bucket={}, key={}, versionId={}", bucket, key, versionId, error);
        }
    }

    private ResponseStatusException unavailable(String message) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }

    private boolean isNewVersion(String version) {
        return version != null && !version.isBlank() && !"null".equals(version);
    }
}
