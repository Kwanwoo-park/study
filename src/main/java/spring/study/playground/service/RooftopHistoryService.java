package spring.study.playground.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.playground.entity.PlaygroundMessage;
import spring.study.playground.repository.PlaygroundMessageRepository;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class RooftopHistoryService {
    private static final PageRequest HISTORY_PAGE = PageRequest.of(0, 100);
    private final PlaygroundMessageRepository messages;

    public record Line(String id, String name, String text, boolean mine) {}
    public record Page(List<Line> lines, String nextBefore) {}
    public record ReportTarget(long author, String name, String text) {}

    @Transactional
    public String save(Member sender, String name, String text) {
        return messages.save(new PlaygroundMessage(sender, name, text)).getId().toString();
    }

    @Transactional(readOnly = true)
    public Page page(long viewer, String before) {
        Slice<PlaygroundMessage> page = before == null ? messages.findAllByOrderByIdDesc(HISTORY_PAGE)
                : messages.findByIdLessThanOrderByIdDesc(messageId(before), HISTORY_PAGE);
        List<PlaygroundMessage> rows = page.getContent();
        List<Line> lines = new ArrayList<>(rows.size());
        for (int i = rows.size() - 1; i >= 0; i--) {
            PlaygroundMessage row = rows.get(i);
            lines.add(new Line(row.getId().toString(), row.getDisplayName(), row.getBody(), row.getMember().getId() == viewer));
        }
        String nextBefore = page.hasNext() ? lines.get(0).id() : null;
        return new Page(lines, nextBefore);
    }

    @Transactional(readOnly = true)
    public ReportTarget reportTarget(long reporter, String id) {
        PlaygroundMessage row = messages.findById(messageId(id))
                .filter(message -> message.getMember().getId() != reporter)
                .orElseThrow(() -> new IllegalArgumentException("다른 회원의 대화를 선택해 주세요."));
        return new ReportTarget(row.getMember().getId(), row.getDisplayName(), row.getBody());
    }

    private long messageId(String value) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) return id;
        } catch (NumberFormatException ignored) {
            // Use the same user-facing error for all invalid cursors and message IDs.
        }
        throw new IllegalArgumentException("대화 번호가 올바르지 않습니다.");
    }
}
