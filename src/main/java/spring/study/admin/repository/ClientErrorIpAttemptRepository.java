package spring.study.admin.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import spring.study.admin.entity.ClientErrorIpAttempt;

import java.time.Instant;

public interface ClientErrorIpAttemptRepository extends Repository<ClientErrorIpAttempt, String> {
    @Modifying
    @Query(value = """
            INSERT INTO client_error_ip_attempt (ip_address)
            VALUES (:address)
            ON DUPLICATE KEY UPDATE ip_address = :address
            """, nativeQuery = true)
    void ensureAttempt(@Param("address") String address);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from ClientErrorIpAttempt attempt where attempt.ipAddress = :address")
    ClientErrorIpAttempt findAttemptForUpdate(@Param("address") String address);

    @Modifying
    @Query("""
            delete from ClientErrorIpAttempt attempt
            where (attempt.lastErrorAt is null or attempt.lastErrorAt < :cutoff)
              and (attempt.comparisonAt is null or attempt.comparisonAt < :cutoff)
            """)
    void deleteExpired(@Param("cutoff") Instant cutoff);
}
