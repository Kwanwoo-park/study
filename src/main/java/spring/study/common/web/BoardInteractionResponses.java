package spring.study.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import spring.study.common.dto.PageView;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Map;

/** Response contract shared by comments, replies and favorites on the same post. */
public final class BoardInteractionResponses {
    private BoardInteractionResponses() {}

    public static ResponseEntity<?> discussionPage(Member viewer, int cursor, int limit, long total, List<?> rows) {
        return ResponseEntity.ok(Map.of(
                "result", 10L,
                "member", viewer.getEmail(),
                "totalCount", total,
                "nextCursor", PageView.nextCursor(cursor, limit, total),
                "list", rows
        ));
    }

    public static ResponseEntity<?> forbiddenBoard() {
        return forbidden("접근할 수 없는 게시글입니다");
    }

    public static ResponseEntity<?> forbiddenComment() {
        return forbidden("본인이 작성한 댓글만 수정하거나 삭제할 수 있습니다");
    }

    public static ResponseEntity<?> forbiddenReply() {
        return forbidden("본인이 작성한 답글만 수정하거나 삭제할 수 있습니다");
    }

    private static ResponseEntity<?> forbidden(String message) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("result", -403L, "message", message));
    }
}
