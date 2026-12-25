package spring.study.admin.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import spring.study.admin.entity.AdminAuthenticator;

public interface AdminAuthenticatorRepository extends JpaRepository<AdminAuthenticator, Long> {
    @Modifying(flushAutomatically = true)
    @Query("""
            update AdminAuthenticator a set a.lastStep = :step
            where a.memberId = :id and a.ciphertext = :ciphertext and a.lastStep < :step
            """)
    int advance(Long id, String ciphertext, long step);
}
