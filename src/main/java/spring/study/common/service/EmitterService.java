package spring.study.common.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.common.repository.EmitterRepository;
import spring.study.notification.dto.NotificationReadState;

import java.io.IOException;
import java.util.Map;
import java.util.function.BooleanSupplier;

@Service
@Slf4j
@RequiredArgsConstructor
public class EmitterService {
    private final EmitterRepository emitterRepository;

    public Map<String, SseEmitter> find(String id) {
        return emitterRepository.findMemberEmitters(id);
    }

    public Object saveEventCache(String id, Object notification) {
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

    public Map<String, Object> findCachedEvents(String id) {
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

    public void deleteAll(String id) {
        emitterRepository.clearMemberEvents(id);
    }
}
