package spring.study.notification.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import spring.study.notification.entity.PushDevice;

import java.util.List;

public interface PushDeviceRepository extends JpaRepository<PushDevice, String> {
    List<PushDevice> findByMemberId(Long memberId);
    void deleteByIdAndMemberId(String id, Long memberId);
    void deleteByIdAndToken(String id, String token);
}
