package spring.study.member.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.facade.BoardBookmarkFacade;
import spring.study.common.component.DailyQuotes;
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
    public ResponseEntity<?> dailyQuote() {
        auth.requireMember();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(quotes.today());
    }

    @GetMapping("/profile")
    public ResponseEntity<?> profile(@RequestParam(required = false) String email) {
        Member viewer = auth.requireMember();
        return mobileReads.profile(viewer, email);
    }

    @GetMapping("/rooftop/count")
    public ResponseEntity<?> rooftopCount() {
        auth.requireMember();
        return mobileReads.rooftopCount();
    }

    @GetMapping("/board/matches")
    public ResponseEntity<?> matches(@RequestParam(defaultValue = "") String query,
                                     @RequestParam(defaultValue = "false") boolean savedOnly,
                                     @RequestParam(required = false) BoardSearchGroup group,
                                     @RequestParam(defaultValue = "0") int page) {
        Member viewer = auth.requireMember();
        return mobileReads.matches(viewer, query.strip(), savedOnly, group, page);
    }

    @GetMapping("/bookmarks")
    public ResponseEntity<?> bookmarks(@RequestParam(defaultValue = "0") int page) {
        Member member = auth.requireMember();
        return bookmarks.list(member, page);
    }

    @GetMapping("/week")
    public ResponseEntity<?> week(@RequestParam(defaultValue = "0") int weeksAgo) {
        Member member = auth.requireMember();
        return weekReview.api(member, weeksAgo);
    }

    @GetMapping("/collection/total")
    public ResponseEntity<?> collectionTotal() {
        Member member = auth.requireMember();
        return mobileReads.collectionTotal(member);
    }

    @GetMapping("/contact")
    public ResponseEntity<?> contact() {
        Member member = auth.requireMember();
        return mobileReads.contact(member);
    }

    @GetMapping("/transfer/recipients")
    public ResponseEntity<?> recipients(@RequestParam String email) {
        auth.requireMember();
        return mobileReads.recipients(email);
    }
}
