package spring.study.todo.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.todo.component.WeekReview;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class WeekReviewApiFacade {
    private final WeekReview reviews;

    public ResponseEntity<?> week(Member member, int weeksAgo) {
        WeekReview.Week review = reviews.load(member, weeksAgo);
        return ApiResponses.ok(Map.of(
                "period", review.start() + " ~ " + review.end(), "completedCount", review.completed().getTotalElements(),
                "diaryCount", review.diaries().getTotalElements(), "todos", review.completed().getContent(),
                "diaries", review.diaries().getContent()));
    }
}
