package spring.study.admin.component;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import spring.study.admin.dto.AdminFileResponseDto;
import spring.study.admin.entity.AdminFile;
import spring.study.admin.repository.AdminFileRepository;
import spring.study.common.exception.BusinessStateException;
import java.util.Objects;

@Component
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminFileMetadata {
    private final AdminFileRepository files;

    public record Target(String name, String id, String version) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String pin(String name, String id, String version) {
        AdminFile current = files.findFirstByOriginalFilenameOrderByCreatedAtDescIdDesc(name).orElseThrow(this::conflict);
        if (!id.equals(current.getId())) throw conflict();
        if (current.getS3VersionId() == null) current.pinVersion(version);
        return current.getS3VersionId();
    }

    // InnoDB locks the indexed name range even when this is the first upload for a name.
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.SERIALIZABLE)
    public AdminFileResponseDto store(Target target, String newVersion, long size, Long uploader, Completion completion) {
        completion.watch();
        AdminFile current = files.findFirstByOriginalFilenameOrderByCreatedAtDescIdDesc(target.name()).orElse(null);
        if (current == null) {
            if (target.version() != null) throw conflict();
            current = new AdminFile(target.id(), target.name(), size, uploader);
        } else if (!target.id().equals(current.getId()) || !Objects.equals(target.version(), current.getS3VersionId())) {
            throw conflict();
        }
        current.recordUpload(size, uploader, newVersion);
        return AdminFileResponseDto.from(files.saveAndFlush(current));
    }

    private BusinessStateException conflict() {
        return new BusinessStateException("같은 이름의 파일이 변경되었습니다. 목록을 확인한 후 다시 시도해 주세요.");
    }

    /** A failed commit can have an unknown outcome. Never delete a possibly committed S3 version. */
    public static final class Completion implements TransactionSynchronization {
        private int status = STATUS_ROLLED_BACK;

        void watch() {
            TransactionSynchronizationManager.registerSynchronization(this);
            status = STATUS_UNKNOWN;
        }

        @Override
        public void afterCompletion(int status) {
            this.status = status;
        }

        public boolean rolledBack() {
            return status == STATUS_ROLLED_BACK;
        }

        public boolean unknown() {
            return status == STATUS_UNKNOWN;
        }
    }
}
