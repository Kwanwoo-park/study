package spring.study.studio.social;

import java.time.LocalDate;
import java.util.UUID;

public record TaskEdit(String body, long assignee, LocalDate due, Long meetingId, UUID key) {
    public TaskEdit(String body, long assignee, LocalDate due) {
        this(body, assignee, due, null, null);
    }
}
