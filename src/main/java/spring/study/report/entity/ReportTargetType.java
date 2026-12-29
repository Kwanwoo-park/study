package spring.study.report.entity;

public enum ReportTargetType {
    MEMBER,
    BOARD,
    TEMPLATE,
    COMMENT,
    CHAT_MESSAGE,
    FORBIDDEN_WORD;

    public boolean supportsContentDeletion() {
        return switch (this) {
            case BOARD, COMMENT, CHAT_MESSAGE, TEMPLATE -> true;
            case MEMBER, FORBIDDEN_WORD -> false;
        };
    }
}
