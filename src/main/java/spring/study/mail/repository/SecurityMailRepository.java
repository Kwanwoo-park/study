package spring.study.mail.repository;

import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;
import spring.study.mail.entity.SecurityMail;
import spring.study.member.entity.Member;
import java.util.Optional;
import java.time.Instant;
import java.util.List;

public interface SecurityMailRepository extends JpaRepository<SecurityMail, Long> {
    List<SecurityMail> findFirst25ByDueAtLessThanEqualOrderByDueAtAscIdAsc(Instant now);
    long countByDueAtIsNull();

    @Transactional @Modifying
    @Query("""
        update SecurityMail m set m.lease=:lease, m.dueAt=:until, m.attempts=m.attempts+1
        where m.id=:id and m.attempts=:attempts and m.dueAt<=:now
        """)
    int claim(long id, int attempts, Instant now, String lease, Instant until);

    @Query("""
        select m from SecurityMail job join member m on m.id = job.memberId
        where job.id = :id and job.lease = :lease
        """)
    Optional<Member> findRecipient(long id, String lease);

    @Transactional @Modifying
    @Query("delete from SecurityMail m where m.id=:id and m.lease=:lease")
    int complete(long id, String lease);

    @Transactional @Modifying
    @Query("update SecurityMail m set m.lease=null, m.dueAt=:next where m.id=:id and m.lease=:lease")
    int retry(long id, String lease, Instant next);

    @Transactional @Modifying
    @Query("delete from SecurityMail m where m.createdAt<:before")
    int clean(Instant before);
}
