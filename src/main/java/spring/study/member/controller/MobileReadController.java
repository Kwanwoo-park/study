package spring.study.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.board.facade.BoardBookmarkFacade;
import spring.study.common.component.DailyQuotes;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.dto.MobileCapabilities;
import spring.study.member.entity.Member;
import spring.study.member.facade.MobileReadFacade;
import spring.study.todo.facade.WeekReviewFacade;

import java.time.Duration;

@RestController
@RequestMapping("/api/mobile")
@RequiredArgsConstructor
public class MobileReadController {
    private final JwtManager auth;
    private final CommonFacade common;
    private final BoardBookmarkFacade bookmarks;
    private final WeekReviewFacade weekReview;
    private final MobileReadFacade mobileReads;
    private final DailyQuotes quotes;

    @GetMapping("/capabilities")
    public ResponseEntity<MobileCapabilities> capabilities() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(MobileCapabilities.CURRENT);
    }

    @GetMapping("/daily-quote")
    public ResponseEntity<?> dailyQuote(HttpServletRequest request) {
        if (auth.getLoginMember(request) == null) return common.unauthorized();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(quotes.today());
    }

    @GetMapping("/bookmarks")
    public ResponseEntity<?> bookmarks(@RequestParam(defaultValue = "0") int page, HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : bookmarks.list(member, page);
    }

    @GetMapping("/week")
    public ResponseEntity<?> week(@RequestParam(defaultValue = "0") int weeksAgo, HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : weekReview.api(member, weeksAgo);
    }

    @GetMapping("/collection/total")
    public ResponseEntity<?> collectionTotal(HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : mobileReads.collectionTotal(member);
    }

    @GetMapping("/contact")
    public ResponseEntity<?> contact(HttpServletRequest request) {
        Member member = auth.getLoginMember(request);
        return member == null ? common.unauthorized() : mobileReads.contact(member);
    }

    @GetMapping("/transfer/recipients")
    public ResponseEntity<?> recipients(@RequestParam String email, HttpServletRequest request) {
        return auth.getLoginMember(request) == null ? common.unauthorized() : mobileReads.recipients(email);
    }
}
