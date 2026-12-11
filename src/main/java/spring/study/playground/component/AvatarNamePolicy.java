package spring.study.playground.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;

import java.text.Normalizer;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class AvatarNamePolicy {
    public static final int MAX_LENGTH = 24;
    private static final Pattern EDGE_SPACE = Pattern.compile("(?U)^\\s+|\\s+$");
    private static final Pattern VISIBLE = Pattern.compile("[\\p{L}\\p{N}\\p{P}\\p{S}]");
    private final ForbiddenService forbidden;

    public String validate(String input) {
        String name = EDGE_SPACE.matcher(Normalizer.normalize(input, Normalizer.Form.NFC)).replaceAll("");
        if (name.isEmpty()) return null;
        if (name.codePointCount(0, name.length()) > MAX_LENGTH) {
            throw new IllegalArgumentException("캐릭터 이름은 24자까지 입력할 수 있어요.");
        }
        if (name.contains("@") || name.contains("＠")) {
            throw new IllegalArgumentException("캐릭터 이름에 이메일 주소나 @를 사용할 수 없어요.");
        }
        if (!VISIBLE.matcher(name).find() || name.codePoints().anyMatch(AvatarNamePolicy::invalidCharacter)) {
            throw new IllegalArgumentException("캐릭터 이름에 표시할 수 없는 문자가 있어요.");
        }
        if (forbidden.findWordList(Status.APPROVAL, name) != 0) {
            throw new IllegalArgumentException("금칙어가 포함된 캐릭터 이름은 사용할 수 없어요.");
        }
        return name;
    }

    private static boolean invalidCharacter(int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.CONTROL, Character.SURROGATE, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true;
            // Joiners are part of ordinary script and emoji sequences.
            case Character.FORMAT -> codePoint != 0x200C && codePoint != 0x200D;
            default -> false;
        };
    }
}
