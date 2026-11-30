package spring.study.mail.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.mail.entity.EmailVerificationAttempt;

import java.time.Instant;
import java.util.List;

public interface EmailVerificationAttemptRepository extends JpaRepository<EmailVerificationAttempt, String> {
    @Modifying
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            INSERT INTO email_verification_attempt (email_digest, blocked_at, blocked_email)
            VALUES (:emailDigest, :blockedAt, :emailAddress)
            ON DUPLICATE KEY UPDATE
                blocked_at = COALESCE(blocked_at, :blockedAt),
                blocked_email = COALESCE(blocked_email, :emailAddress)
            """, nativeQuery = true)
    void block(@Param("emailDigest") String emailDigest, @Param("blockedAt") Instant blockedAt,
               @Param("emailAddress") String emailAddress);

    boolean existsByEmailDigestAndBlockedAtIsNotNull(String emailDigest);

    List<EmailVerificationAttempt> findAllByBlockedAtIsNotNullOrderByBlockedAtDesc();
}
