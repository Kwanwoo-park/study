package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.entity.AccountType;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.board.component.BoardPurchases;
import spring.study.board.dto.BoardPurchaseRequest;
import spring.study.board.service.BoardService;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class BoardPaymentApiFacade {
    private final BoardService boards;
    private final VisibilityAccessPolicy visibility;
    private final BoardPurchases purchases;
    private final AccountService accounts;
    private final AccountTransactionService ledger;
    private final TransactionAlerts alerts;

    public ResponseEntity<?> options(Member member, String token) {
        var checking = accounts.findActiveByMember(member).stream()
                .filter(a -> a.getAccountType() == AccountType.DEPOSIT_WITHDRAWAL)
                .map(a -> Map.of("account", a.getAccount(), "name", a.getName(), "amount", a.getAmount())).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("accounts", checking, "token", token));
    }

    @Transactional
    public ResponseEntity<?> purchase(Member buyer, BoardPurchaseRequest request) {
        if (request.boardId() == null || request.boardId() < 1) throw new IllegalArgumentException("게시글을 선택해 주세요.");
        // Serialize retries even when two devices selected different debit accounts.
        var board = boards.lockPublished(request.boardId());
        if (!visibility.canPreviewBoard(board, buyer))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "비공개 게시글입니다.");
        if (!board.isPaid() || board.getMember().getId().equals(buyer.getId()))
            throw new IllegalArgumentException("무료 글이나 본인 글은 결제할 수 없습니다.");
        var existing = purchases.receipt(buyer, board.getId());
        if (existing.isPresent()) return receipt(existing.get().getTransactionId(), true);
        if (request.expectedPrice() != board.getPrice())
            throw new BusinessStateException("결제 금액이 다릅니다. 글을 새로 열어 가격을 확인해 주세요.");

        var pair = accounts.lockPair(request.account(), board.getPayoutAccount());
        accounts.pay(pair[0], buyer, pair[1], board.getMember(), board.getPrice(),
                "유료 게시글 #" + board.getId(), board.getId().toString());
        var payment = ledger.recordPayment(pair[0], pair[1], board.getPrice(), "유료 게시글 #" + board.getId());
        purchases.record(board, buyer, payment);
        alerts.send(payment);
        return receipt(payment.getId(), false);
    }

    private ResponseEntity<?> receipt(Long id, boolean alreadyPurchased) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "result", 10, "transactionId", id, "alreadyPurchased", alreadyPurchased));
    }

    public String history(Model model, Member member, int page) {
        MemberNavigation.addTo(model, member);
        model.addAttribute("purchases", purchases.list(member, page));
        return "board/purchases";
    }
}
