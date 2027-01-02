package spring.study.notification.repository;

import org.springframework.data.domain.PageRequest;
import spring.study.member.entity.Member;
import spring.study.notification.dto.NotificationItem;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.NotificationPeriod;
import spring.study.notification.entity.Status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Stable sections for one inbox snapshot, even when a later read changes the visible badge. */
public record NotificationHistoryQuery(NotificationRepository repository, Member member, Group group, LocalDateTime asOf) {
    private static final int SIZE = 30;

    public record Page(List<NotificationItem> items, boolean hasMore, LocalDateTime beforeTime, Long beforeId, Status beforeStatus) {}

    public Page fetch(NotificationPeriod period, LocalDateTime beforeTime, Long beforeId, Status beforeStatus) {
        if ((beforeTime == null) != (beforeId == null) || (beforeStatus != null && beforeId == null))
            throw new IllegalArgumentException("알림 조회 커서를 확인해주세요");
        if (beforeId != null && beforeStatus == null)
            beforeStatus = legacySection(beforeTime, beforeId);

        // Fetch at most one extra row in total. Each section has its own chronological cursor.
        var rows = new ArrayList<NotificationItem>(SIZE + 1);
        if (beforeStatus != Status.READ)
            rows.addAll(repository.findUnreadHistory(member, group, asOf, beforeTime, beforeId, PageRequest.of(0, SIZE + 1)));
        int unread = rows.size();
        if (unread <= SIZE) {
            boolean continuing = beforeStatus == Status.READ;
            rows.addAll(repository.findReadHistory(member, group, asOf, period.since(asOf), continuing ? beforeTime : null, continuing ? beforeId : null, PageRequest.of(0, SIZE + 1 - unread)));
        }

        boolean more = rows.size() > SIZE;
        if (more) rows.remove(SIZE);
        // An empty period still needs the previous cursor when the client widens the range.
        if (!rows.isEmpty()) {
            NotificationItem last = rows.get(rows.size() - 1);
            beforeTime = last.updateTime();
            beforeId = last.id();
            beforeStatus = rows.size() <= unread ? Status.UNREAD : Status.READ;
        }
        return new Page(rows, more, beforeTime, beforeId, beforeStatus);
    }

    private Status legacySection(LocalDateTime time, Long id) {
        // If the row was deleted, prefer revisiting a boundary to dropping unseen notifications.
        boolean unread = repository.wasUnread(member, group, asOf, id, time)
                .orElseGet(() -> !repository.unreadIdsAt(member, group, asOf, PageRequest.of(0, 1)).isEmpty());
        return unread ? Status.UNREAD : Status.READ;
    }
}
