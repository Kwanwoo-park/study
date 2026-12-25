package spring.study.admin.repository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import spring.study.admin.entity.AdminRecoveryCode;

import java.time.Instant;

public interface AdminRecoveryCodeRepository extends Repository<AdminRecoveryCode, String> {
    interface Status {
        long getRemaining();
        Instant getIssuedAt();
        Instant getLastUsedAt();
    }

    @Query("""
            select count(c) - count(c.usedAt) as remaining, max(c.issuedAt) as issuedAt,
                   max(c.usedAt) as lastUsedAt from AdminRecoveryCode c where c.member.id = :memberId
            """)
    Status status(Long memberId);

    boolean existsByMemberIdAndUsedAtIsNull(Long memberId);

    @Modifying
    @Query("delete from AdminRecoveryCode c where c.member.id = :memberId")
    int discard(Long memberId);

    @Modifying
    @Query("""
            update AdminRecoveryCode c set c.usedAt = :now
            where c.member.id = :memberId and c.codeHash = :hash and c.usedAt is null
            """)
    int consume(Long memberId, String hash, Instant now);
}
