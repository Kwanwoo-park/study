package spring.study.notification.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import spring.study.notification.entity.PushDevice;
import spring.study.notification.repository.PushDeviceRepository;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class PushDeviceService {
    private final PushDeviceRepository devices;

    public void register(UUID installation, Long memberId, PushDevice.Platform platform, String token, String sessionId, boolean actions) {
        if (platform == PushDevice.Platform.MACOS && (sessionId == null || sessionId.isBlank()))
            throw new IllegalArgumentException("Mac 푸시에는 로그인 세션이 필요합니다");
        if (platform == null || token == null || !token.matches(platform != PushDevice.Platform.ANDROID
                ? "[a-fA-F0-9]{32,512}" : "[A-Za-z0-9:_-]{10,512}")) {
            throw new IllegalArgumentException("유효한 기기 토큰을 입력해 주세요");
        }
        devices.save(new PushDevice(installation.toString(), memberId, platform, token, sessionId).withActions(actions));
    }

    public void unregister(UUID installation, Long memberId) {
        devices.deleteByIdAndMemberId(installation.toString(), memberId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void discard(PushDevice device) {
        devices.deleteByIdAndToken(device.getId(), device.getToken());
    }

    @Transactional(readOnly = true)
    public List<PushDevice> find(Long memberId) {
        return devices.findByMemberId(memberId);
    }
}
