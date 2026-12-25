package spring.study.member.component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/** Only new secrets are evaluated. Existing BCrypt hashes remain usable. */
public final class PasswordPolicy {
    private static final Set<String> COMMON = Set.of(
            "password", "qwerty", "qwertyuiop", "iloveyou", "letmein", "admin", "kwanwoostudy",
            "1234567890", "123456789", "0123456789", "abcdefghijklmnopqrstuvwxyz");

    private PasswordPolicy() {}

    public static String problem(String value, String email) {
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) < 15)
            return "새 비밀번호는 15자 이상 입력해 주세요.";
        if (value.getBytes(StandardCharsets.UTF_8).length > 72)
            return "비밀번호는 UTF-8 기준 72바이트까지 가능합니다. 한글은 보통 한 글자에 3바이트입니다.";
        String lower = value.strip().toLowerCase(Locale.ROOT);
        String simple = lower.replaceAll("[^a-z0-9]", "");
        boolean repeated = lower.matches("(?s)(.{1,12})\\1+");
        if (repeated || COMMON.stream().anyMatch(word -> simple.startsWith(word)
                && simple.substring(word.length()).matches("[0-9]*"))
                || email != null && lower.equals(email.strip().toLowerCase(Locale.ROOT)))
            return "이메일과 같거나 흔한 단어·반복 패턴으로 된 비밀번호는 사용할 수 없습니다.";
        return null;
    }
}
