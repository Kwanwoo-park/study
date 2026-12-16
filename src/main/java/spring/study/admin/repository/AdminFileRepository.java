package spring.study.admin.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import spring.study.admin.entity.AdminFile;

import java.util.Optional;

public interface AdminFileRepository extends JpaRepository<AdminFile, String> {
    interface Head {
        String getId();
        String getS3VersionId();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    Optional<Head> findFirstProjectedByOriginalFilenameOrderByCreatedAtDescIdDesc(String originalFilename);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AdminFile> findFirstByOriginalFilenameOrderByCreatedAtDescIdDesc(String originalFilename);
}
