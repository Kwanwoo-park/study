package spring.study.playground.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import spring.study.playground.entity.PlaygroundMessage;

public interface PlaygroundMessageRepository extends JpaRepository<PlaygroundMessage, Long> {
    Slice<PlaygroundMessage> findAllByOrderByIdDesc(Pageable limit);

    Slice<PlaygroundMessage> findByIdLessThanOrderByIdDesc(long before, Pageable limit);
}
