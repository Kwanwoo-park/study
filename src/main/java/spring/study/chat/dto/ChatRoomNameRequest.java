package spring.study.chat.dto;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record ChatRoomNameRequest(String name) {
    public String normalized() {
        if (name == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이름을 확인해 주세요.");
        String title = name.strip();
        if (title.length() > 80 || title.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이름은 한 줄로 80자 이내로 입력해 주세요.");
        }
        return title;
    }
}
