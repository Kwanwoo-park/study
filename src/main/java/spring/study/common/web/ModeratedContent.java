package spring.study.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

/** Empty text has a different result code for creating and editing a reply. */
public enum ModeratedContent {
    BOARD(-99, "게시글 내용이 없습니다"),
    COMMENT(-10, "댓글이 입력되지 않았습니다"),
    NEW_REPLY(-99, "답글이 없습니다"),
    REPLY_EDIT(-10, "답글이 없습니다"),
    CHAT(-10, "메시지가 입력되지 않았습니다");

    private final int emptyResult;
    private final String emptyMessage;

    ModeratedContent(int emptyResult, String emptyMessage) {
        this.emptyResult = emptyResult;
        this.emptyMessage = emptyMessage;
    }

    public ResponseEntity<?> rejectionFor(int risk) {
        if (risk == 0) return null;
        if (risk == -99) {
            return ResponseEntity.badRequest().body(Map.of("result", emptyResult, "message", emptyMessage));
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("result", -risk, "message", "금칙어를 사용하였습니다"));
    }
}
