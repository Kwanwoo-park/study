package spring.study.admin.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.component.AdminFileMetadata;
import spring.study.admin.component.AdminFileMetadata.Target;
import spring.study.admin.component.AdminFileStorage;
import spring.study.admin.dto.AdminFileResponseDto;
import spring.study.admin.dto.Download;
import spring.study.admin.entity.AdminFile;
import spring.study.admin.repository.AdminFileRepository;

import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminFileService {
    private final AdminFileRepository adminFileRepository;
    private final AdminFileStorage storage;
    private final AdminFileMetadata metadataStore;

    @Transactional(readOnly = true)
    public Page<AdminFileResponseDto> list(int page) {
        if (page < 0 || page > 1000000)
            throw new IllegalArgumentException("올바른 페이지 번호를 입력해 주세요");

        return adminFileRepository.findAll(PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "createdAt", "id"))).map(AdminFileResponseDto::from);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AdminFileResponseDto upload(MultipartFile file, Long uploadedBy) {
        if (file == null) throw new IllegalArgumentException("업로드할 파일을 선택해 주세요");
        String name = safeFilename(file.getOriginalFilename());
        storage.verifyUploadBucket();
        Target target = prepare(name);
        AdminFileMetadata.Completion completion = new AdminFileMetadata.Completion();
        String version = storage.put(target.id(), name, file);
        try {
            return metadataStore.store(target, version, file.getSize(), uploadedBy, completion);
        } catch (RuntimeException failure) {
            if (completion.rolledBack()) storage.removeFailedUpload(target.id(), version);
            else if (completion.unknown()) log.error("관리자 파일 DB 커밋 결과 확인 필요: id={}, versionId={}", target.id(), version);
            throw failure;
        }
    }

    private Target prepare(String name) {
        Optional<AdminFileRepository.Head> head =
                adminFileRepository.findFirstProjectedByOriginalFilenameOrderByCreatedAtDescIdDesc(name);
        if (head.isEmpty()) return new Target(name, UUID.randomUUID().toString(), null);
        String id = head.get().getId();
        String version = head.get().getS3VersionId();
        if (version == null) version = metadataStore.pin(name, id, storage.currentVersion(id));
        return new Target(name, id, version);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Download download(String id) {
        validateId(id);
        AdminFile file = adminFileRepository.findById(id).orElseThrow(this::notFound);
        return new Download(AdminFileResponseDto.from(file), storage.open(id, file.getS3VersionId()));
    }

    private void validateId(String id) {
        if (id == null || !id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) throw notFound();
    }

    private String safeFilename(String filename) {
        if (filename == null)
            throw new IllegalArgumentException("파일 이름이 필요합니다");

        String normalized = filename.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\\p{Cf}]", "_").strip();

        if (name.isBlank() || name.equals(".") || name.equals("..") || name.length() > 255) {
            throw new IllegalArgumentException("파일 이름은 1~255자로 지정해 주세요");
        }

        return name;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "파일을 찾을 수 없습니다");
    }
}
