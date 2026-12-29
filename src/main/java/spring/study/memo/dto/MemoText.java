package spring.study.memo.dto;

/** Drafts may start blank. Direct database creation still requires user-entered text. */
public record MemoText(String title, String content) {
    public static final String UNTITLED = "제목 없는 메모";
    public static final int MAX_TITLE = 120;
    public static final int MAX_CONTENT = 20_000;

    public static MemoText fromInput(String title, String content) {
        return new MemoText(title == null || title.isBlank() ? UNTITLED : title.strip(),
                content == null ? "" : content);
    }

    public void validateLength() {
        if (title.length() > MAX_TITLE || content.length() > MAX_CONTENT)
            throw new IllegalArgumentException("제목은 120자, 내용은 20,000자 이내로 작성해 주세요");
    }
}
