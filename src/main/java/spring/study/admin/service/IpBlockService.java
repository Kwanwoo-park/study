package spring.study.admin.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.entity.BlockedIp;
import spring.study.admin.dto.IpBlockedEvent;
import spring.study.admin.repository.BlockedIpRepository;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class IpBlockService {
    private final BlockedIpRepository repository;
    private final ApplicationEventPublisher events;

    public boolean isBlocked(String canonicalAddress) {
        return canonicalAddress != null && repository.findById(canonicalAddress).filter(block -> !block.historical()).isPresent();
    }

    public boolean permits(String canonicalAddress) {
        try {
            return !isBlocked(canonicalAddress);
        } catch (DataAccessException | TransactionException failure) {
            return false;
        }
    }

    @Transactional
    public void block(String canonicalAddress, Long administratorId) {
        Optional<BlockedIp> existing = repository.findById(canonicalAddress);
        if (existing.isPresent()) {
            if (!existing.get().historical()) return;
            existing.get().confirmManualBlock(administratorId);
        } else {
            repository.saveAndFlush(new BlockedIp(canonicalAddress, administratorId));
        }
        events.publishEvent(new IpBlockedEvent(canonicalAddress));
    }

    public List<BlockedIp> list() {
        return repository.findAllByOrderByBlockedAtDescIpAddressAsc().stream()
                .filter(block -> !block.historical()).toList();
    }

    public List<BlockedIp> previousAutomaticBlocks() {
        return repository.findTop30ByBlockedByMemberIdIsNullAndRuleInOrderByBlockedAtDesc(
                List.of("REPEATED_4XX", "LOGIN_FAILURES"));
    }
}
