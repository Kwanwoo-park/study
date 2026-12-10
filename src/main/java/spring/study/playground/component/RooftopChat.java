package spring.study.playground.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.chat.entity.ChatMessage;
import spring.study.common.component.ModerationPolicy;
import spring.study.member.entity.Member;
import spring.study.report.dto.ReportRequestDto;
import spring.study.report.entity.ReportReason;
import spring.study.report.entity.ReportTargetType;
import spring.study.report.facade.ReportFacade;

@Component
@RequiredArgsConstructor
public class RooftopChat {
    private final RooftopRoom room;
    private final ModerationPolicy moderation;
    private final ReportFacade reports;

    boolean say(String connection, Member sender, String raw) {
        String text = raw.strip();
        if (text.isEmpty() || text.length() > 180) throw new IllegalArgumentException("대화는 1~180자로 입력해 주세요.");
        int risk = moderation.validate(text, sender);
        if (risk == 3) return false;
        room.say(connection, risk > 0 ? ChatMessage.CENSORED_MESSAGE : text);
        return true;
    }

    void report(String connection, Member reporter, String id, String reason) {
        var entry = room.reported(connection, id);
        ReportRequestDto request = new ReportRequestDto();
        ReportReason category = switch (reason) {
            case "SPAM" -> ReportReason.SPAM;
            case "ABUSE" -> ReportReason.ABUSE;
            case "HATE" -> ReportReason.HATE;
            case "PERSONAL_INFO" -> ReportReason.PERSONAL_INFO;
            default -> throw new IllegalArgumentException("신고 사유를 선택해 주세요.");
        };
        request.setTargetType(ReportTargetType.MEMBER);
        request.setTargetId(Long.toString(entry.author()));
        request.setReason(category);
        request.setDescription("옥상 놀이터 대화에서 접수한 회원 신고");
        request.setSnapshot(entry.line().name() + " · " + entry.line().text());
        reports.create(request, reporter);
    }
}
