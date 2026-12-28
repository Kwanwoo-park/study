package spring.study.common.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.common.repository.EmitterRepository;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

@Service
@RequiredArgsConstructor
public class EmitterService {
    private final EmitterRepository emitterRepository;

    public NotificationRealtimeEvent saveEventCache(String id, NotificationRealtimeEvent notification) {
        return emitterRepository.saveEventCache(id, notification);
    }

    public Map<String, SseEmitter> applyReadState(NotificationReadState read) {
        if (!emitterRepository.applyReadState(read))
            return Map.of();

        return emitterRepository.findMemberEmitters(read.memberId().toString());
    }

    public Map<String, SseEmitter> findMemberEmitters(String id) {
        return emitterRepository.findMemberEmitters(id);
    }

    public List<NotificationRealtimeEvent> findCachedEvents(String id) {
        return emitterRepository.findCachedEvents(id);
    }

    public void cleanupEventCache() {
        emitterRepository.cleanupExpired();
    }

    public SseEmitter addEmitter(String emitterId, BooleanSupplier connectionAllowed) {
        return emitterRepository.save(emitterId, new SseEmitter(60 * 60 * 1000L) {
            @Override
            public void send(SseEventBuilder event) throws IOException {
                if (connectionAllowed.getAsBoolean()) super.send(event);
                else complete();
            }
        });
    }

    public void deleteById(String emitterId) {
        emitterRepository.deleteById(emitterId);
    }

    public void clearMemberEvents(String id) {
        emitterRepository.clearMemberEvents(id);
    }
}
