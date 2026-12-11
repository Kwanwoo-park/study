package spring.study.playground.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import spring.study.playground.entity.PlaygroundMessage;

import java.util.List;

public interface PlaygroundMessageRepository extends JpaRepository<PlaygroundMessage, Long> {
    List<PlaygroundMessage> findAllByOrderByIdDesc(Pageable limit);

    List<PlaygroundMessage> findByIdLessThanOrderByIdDesc(long before, Pageable limit);
}
