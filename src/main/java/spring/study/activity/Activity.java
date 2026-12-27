package spring.study.activity;

import java.util.UUID;

/** No request DTO, free text, contact information or account number crosses this boundary. */
public record Activity(String eventId, int version, Kind kind, long occurredAt, long actor,
                       String subject, Long related) {
    public enum Kind {
        SIGNUP, LOGIN, BOARD, EDIT, VIEW, LIKE, UNLIKE, COMMENT, REMOVE_COMMENT, SAVE, UNSAVE, SHARE,
        TALK, IMAGE, TODO, DIARY, MEMO, REPORT, CLOSE_REPORT, TRANSFER, REVERSE, NOTIFICATION
    }

    public Activity {
        if (version != 1 || kind == null || actor < 1 || occurredAt <= 0 || subject == null
                || subject.isBlank() || subject.length() > 100 || eventId == null || !UUID.fromString(eventId).toString().equals(eventId))
            throw new IllegalArgumentException("Invalid activity");
        switch (kind) {
            case REPORT, CLOSE_REPORT, TALK, IMAGE -> { }
            default -> {
                if (Long.parseLong(subject) <= 0) throw new IllegalArgumentException("Invalid activity subject");
            }
        }
    }

    public static Activity of(Kind kind, long actor, Object subject, Long related) {
        return new Activity(UUID.randomUUID().toString(), 1, kind, System.currentTimeMillis(), actor,
                String.valueOf(subject), related);
    }

    public static Activity personal(Kind kind, long actor) {
        return of(kind, actor, actor, null);
    }

    public String key() {
        return switch (kind) {
            case REPORT, CLOSE_REPORT -> "report:" + related;
            case TALK, IMAGE -> "room:" + subject;
            case TRANSFER, REVERSE -> "transfer:" + subject;
            case SIGNUP, LOGIN, DIARY, MEMO, TODO, NOTIFICATION -> "member:" + actor;
            default -> "board:" + subject;
        };
    }
}
