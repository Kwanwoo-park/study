package spring.study.board.component;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.entity.AccountTransaction;
import spring.study.board.dto.PurchasedBoard;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardPurchase;
import spring.study.board.repository.BoardPurchaseRepository;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardPurchases {
    private final BoardPurchaseRepository purchases;

    public Optional<BoardPurchase> receipt(Member buyer, Long boardId) {
        return purchases.findByBuyerAndBoardId(buyer, boardId);
    }

    public Set<Long> purchasedIds(Member viewer, List<Board> posts) {
        List<Long> ids = posts.stream().filter(Board::isPaid)
                .filter(b -> !b.getMember().getId().equals(viewer.getId())).map(Board::getId).toList();
        return ids.isEmpty() ? Set.of() : purchases.purchasedIds(viewer, ids);
    }

    public Page<PurchasedBoard> list(Member viewer, int page) {
        return purchases.purchasedPosts(viewer, PageRequest.of(Math.max(0, page), 20));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Board board, Member buyer, AccountTransaction payment) {
        purchases.save(new BoardPurchase(board, buyer, payment));
    }
}
