package spring.study.mail.component;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.component.TransactionRunner;
import spring.study.mail.entity.EmailVerificationAttempt;
import spring.study.mail.repository.EmailVerificationAttemptRepository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:h2:mem:email-verification-attempt-test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({EmailVerificationGuard.class, TransactionRunner.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EmailVerificationGuardPersistenceTest {
    private static final String EMAIL = "blocked@example.test";

    @Autowired EmailVerificationGuard guard;
    @Autowired EmailVerificationAttemptRepository attempts;
    @Autowired TransactionRunner transactions;
    @Autowired JdbcTemplate jdbc;

    @Test
    void repeatedSendsDoNotBlockAnAddressOrCreateAnAttemptRecord() {
        String previousDigest = "a".repeat(64);
        String newDigest = "b".repeat(64);
        jdbc.update("INSERT INTO email_verification_attempt (email_digest) VALUES (?)", previousDigest);

        for (int request = 0; request < 5; request++) {
            guard.requireAllowedForSend(previousDigest, EMAIL);
            guard.requireAllowedForSend(newDigest, "new@example.test");
        }
        assertThat(guard.isBlocked(previousDigest)).isFalse();
        assertThat(attempts.findById(newDigest)).isEmpty();
    }

    @Test
    void blockSurvivesTheRollbackOfAFailedVerification() {
        String emailDigest = "1".repeat(64);
        assertThatThrownBy(() -> transactions.write(() -> {
            guard.block(emailDigest, EMAIL);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        EmailVerificationAttempt savedBlock = attempts.findById(emailDigest).orElseThrow();
        assertThat(savedBlock.getBlockedEmail()).isEqualTo(EMAIL);

        EmailVerificationGuard newGuard = new EmailVerificationGuard(attempts);
        assertThat(newGuard.isBlocked(emailDigest)).isTrue();
        assertThatThrownBy(() -> newGuard.requireAllowed(emailDigest)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void listsOnlyBlocksNewestFirstAndFillsTheAddressOfALegacyBlock() {
        String legacyDigest = "c".repeat(64);
        String pendingDigest = "d".repeat(64);
        String currentDigest = "e".repeat(64);
        Instant legacyBlockedAt = Instant.now().minus(Duration.ofDays(2));
        jdbc.update("INSERT INTO email_verification_attempt (email_digest, blocked_at) VALUES (?, ?)",
                legacyDigest, Timestamp.from(legacyBlockedAt));
        EmailVerificationAttempt legacyBlock = attempts.findById(legacyDigest).orElseThrow();
        assertThat(legacyBlock.getBlockedEmail()).isNull();

        jdbc.update("INSERT INTO email_verification_attempt (email_digest) VALUES (?)", pendingDigest);
        guard.block(currentDigest, EMAIL);
        assertThat(guard.listBlocked()).extracting(EmailVerificationAttempt::getEmailDigest)
                .containsSubsequence(currentDigest, legacyDigest).doesNotContain(pendingDigest);

        assertThatThrownBy(() -> guard.requireAllowedForSend(legacyDigest, "legacy@example.test"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        EmailVerificationAttempt updatedBlock = attempts.findById(legacyDigest).orElseThrow();
        assertThat(updatedBlock.getBlockedEmail()).isEqualTo("legacy@example.test");
        assertThat(updatedBlock.getBlockedAt()).isEqualTo(legacyBlock.getBlockedAt());
    }

    @Test
    void manualBlockIsImmediateAndRepeatedRegistrationKeepsTheOriginalRecord() {
        String emailDigest = "f".repeat(64);

        guard.block(emailDigest, EMAIL);
        EmailVerificationAttempt original = attempts.findById(emailDigest).orElseThrow();
        assertThat(original.getBlockedEmail()).isEqualTo(EMAIL);
        assertThat(original.getBlockedAt()).isNotNull();
        assertThat(guard.isBlocked(emailDigest)).isTrue();

        guard.block(emailDigest, "Blocked@example.test");
        assertThatThrownBy(() -> guard.requireAllowedForSend(emailDigest, EMAIL))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        EmailVerificationAttempt saved = attempts.findById(emailDigest).orElseThrow();
        assertThat(saved.getBlockedAt()).isEqualTo(original.getBlockedAt());
        assertThat(saved.getBlockedEmail()).isEqualTo(EMAIL);
    }

    @Test
    void simultaneousFailuresLeaveOnePermanentBlock() throws Exception {
        String emailDigest = "2".repeat(64);
        ExecutorService workers = Executors.newFixedThreadPool(6);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> requests = new ArrayList<>();
        try {
            for (int index = 0; index < 6; index++) {
                requests.add(workers.submit(() -> {
                    start.await();
                    guard.block(emailDigest, EMAIL);
                    return null;
                }));
            }
            start.countDown();

            for (Future<?> request : requests) request.get(10, TimeUnit.SECONDS);
            assertThat(guard.listBlocked().stream().filter(block -> block.getEmailDigest().equals(emailDigest)))
                    .singleElement().satisfies(block -> {
                        assertThat(block.getBlockedEmail()).isEqualTo(EMAIL);
                        assertThat(block.getBlockedAt()).isNotNull();
                    });
        } finally {
            workers.shutdownNow();
        }
    }
}
