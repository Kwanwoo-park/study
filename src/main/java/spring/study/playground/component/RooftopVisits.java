package spring.study.playground.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import spring.study.playground.entity.AvatarPosition;
import spring.study.playground.service.AvatarService;

@Component
@RequiredArgsConstructor
@Slf4j
class RooftopVisits {
    private final RooftopRoom room;
    private final AvatarService avatars;

    // Serialize restores and writes so a fast reconnect cannot read an older checkpoint.
    // Movement takes only the room lock, which is released before any database write.
    synchronized RooftopRoom.Admission enter(String connection, long member, String name) {
        return room.enter(connection, member, name, avatars.load(member));
    }

    void leave(String connection) {
        Long member = room.leave(connection);
        if (member != null) saveDeparture(member);
    }

    private synchronized void saveDeparture(long member) {
        AvatarPosition position = room.pendingPosition(member);
        if (position != null) save(member, position);
    }

    synchronized void checkpoint() {
        room.positionsToSave().forEach(this::save);
    }

    private void save(long member, AvatarPosition position) {
        try {
            avatars.savePosition(member, position);
            room.positionSaved(member, position);
        } catch (RuntimeException failure) {
            log.warn("옥상 위치를 저장하지 못해 다음 저장 시 다시 시도합니다.", failure);
        }
    }
}
