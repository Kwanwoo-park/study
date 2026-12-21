package spring.study.board.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import spring.study.board.dto.PurchasedBoard;
import spring.study.board.entity.BoardPurchase;
import spring.study.member.entity.Member;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

public interface BoardPurchaseRepository extends JpaRepository<BoardPurchase, Long> {
    Optional<BoardPurchase> findByBuyerAndBoardId(Member buyer, Long boardId);

    @Query("select p.board.id from BoardPurchase p where p.buyer = :buyer and p.board.id in :ids")
    Set<Long> purchasedIds(Member buyer, Collection<Long> ids);

    @Query("""
            select new spring.study.board.dto.PurchasedBoard(b.id, b.member.name, b.preview, p.payment.amount, p.payment.transactionTime)
            from BoardPurchase p join p.board b
            where p.buyer = :viewer and (b.visibility = PUBLIC or exists
                (select f.id from follow f where f.follower = :viewer and f.following = b.member))
            order by p.transactionId desc
            """)
    Page<PurchasedBoard> purchasedPosts(Member viewer, Pageable page);
}
