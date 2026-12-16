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

@Service
@RequiredArgsConstructor
public class IpBlockService {
    private final BlockedIpRepository repository;
    private final ApplicationEventPublisher events;

    public boolean isBlocked(String canonicalAddress) {
        return canonicalAddress != null && repository.existsById(canonicalAddress);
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
        save(new BlockedIp(canonicalAddress, administratorId));
    }

    @Transactional
    public void blockForClientErrors(spring.study.admin.entity.ClientErrorIpAttempt first, String path, Integer status) {
        save(BlockedIp.repeated(first, path, status));
    }

    @Transactional
    public void blockForLoginFailures(String address) {
        save(new BlockedIp(address, null, "LOGIN_FAILURES", null, null));
    }

    private void save(BlockedIp block) {
        if (repository.findById(block.getIpAddress()).isEmpty()) {
            repository.saveAndFlush(block);
            events.publishEvent(new IpBlockedEvent(block.getIpAddress()));
        }
    }

    public List<BlockedIp> list() {
        return repository.findAllByOrderByBlockedAtDescIpAddressAsc();
    }
}
