package spring.study.playground.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import spring.study.member.entity.Member;
import spring.study.playground.entity.PlaygroundAvatar;

import java.util.Optional;

public interface PlaygroundAvatarRepository extends JpaRepository<PlaygroundAvatar, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from member m where m.id = :id")
    Optional<Member> lockOwner(Long id);
}
