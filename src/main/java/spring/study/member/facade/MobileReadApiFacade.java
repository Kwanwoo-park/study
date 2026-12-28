package spring.study.member.facade;

import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.service.BoardService;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.follow.service.FollowService;
import spring.study.playground.component.RooftopRoom;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.account.service.AccountService;
import spring.study.collection.service.CollectionService;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class MobileReadApiFacade {
    private final CollectionService collections;
    private final MemberService members;
    private final AccountService accounts;
    private final FollowService follows;
    private final VisibilityAccessPolicy visibility;
    private final BoardService boards;
    private final RooftopRoom rooftop;

    @Transactional(readOnly = true)
    public ResponseEntity<?> profile(Member viewer, String email) {
        boolean own = email == null || email.equals(viewer.getEmail());
        Member target = own ? viewer : members.findMemberOrNull(email);
        if (!own && !visibility.canViewMember(target, viewer)) return ResponseEntity.status(403).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "followers", follows.countFollowers(target),
                "following", follows.countFollowing(target),
                "canTransfer", !own && !accounts.findActiveByMember(target).isEmpty()));
    }

    public ResponseEntity<?> rooftopCount() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("count", rooftop.size()));
    }

    public ResponseEntity<?> matches(Member viewer, String query, boolean savedOnly, BoardSearchGroup group, int page) {
        if (query.length() > 255 || (query.isEmpty() && !savedOnly) || page < 0 || page > Integer.MAX_VALUE / 10) {
            return ResponseEntity.badRequest().build();
        }
        var cards = boards.searchCards(viewer, query, savedOnly, group, group == null ? 0 : page).stream()
                .map(card -> Map.of("group", card.group(), "hits", card.hits().getContent(), "hasNext", card.hits().hasNext()))
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cards);
    }

    public ResponseEntity<?> collectionTotal(Member member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("total", collections.countByMember(member)));
    }

    public ResponseEntity<?> contact(Member member) {
        Member current = members.findMember(member.getEmail());
        String phone = Objects.toString(current.getPhone(), "").replaceAll("[^0-9]", "");
        String birth = current.getBirth();
        if (birth != null && (birth.isBlank() || birth.equals("1900-01-01"))) birth = null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Contact(phone, birth));
    }

    public ResponseEntity<?> recipients(String email) {
        Member recipient = members.findMember(email);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(accounts.findActiveByMember(recipient).stream()
                        .map(account -> new Recipient(account.getAccount(), account.getName(), account.getAccountType().getDisplayName()))
                        .toList());
    }

    record Contact(String phone, String birth) {}
    record Recipient(String account, String name, String type) {}
}
