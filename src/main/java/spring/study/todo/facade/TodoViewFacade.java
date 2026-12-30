package spring.study.todo.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;
import spring.study.todo.component.WeekReview;

@Service
@RequiredArgsConstructor
public class TodoViewFacade {
    private final WeekReview reviews;

    public String list(Model model, Member member, Long boardId, String roomId, String messageId) {
        MemberNavigation.addWorkspaceTo(model, member);
        model.addAttribute("sourceBoardId", boardId);
        model.addAttribute("sourceRoomId", roomId);
        model.addAttribute("sourceMessageId", messageId);
        return "todo/list";
    }

    public String week(Member member, Model model, int weeksAgo) {
        WeekReview.Week review = reviews.load(member, weeksAgo);
        MemberNavigation.addTo(model, member);
        model.addAttribute("weekStart", review.start());
        model.addAttribute("weekEnd", review.end());
        model.addAttribute("weeksAgo", review.weeksAgo());
        model.addAttribute("completed", review.completed());
        model.addAttribute("diaries", review.diaries());
        return "todo/week";
    }
}
