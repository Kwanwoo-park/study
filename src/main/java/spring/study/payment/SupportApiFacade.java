package spring.study.payment;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.entity.AccountTransaction.PaymentPurpose;
import spring.study.account.entity.AccountType;
import spring.study.account.service.AccountService;
import spring.study.board.service.BoardService;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.dto.MemberChangedEvent;
import spring.study.member.entity.Member;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import static spring.study.payment.PaymentTransfer.*;
import static spring.study.studio.Checks.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SupportApiFacade {
    private final EntityManager em;
    private final AccountService accounts;
    private final BoardService boards;
    private final VisibilityAccessPolicy visibility;
    private final PaymentTransfer transfer;
    private final PaymentApproval approval;
    private final ApplicationEventPublisher events;

    public record AccountOption(String account, String name, long amount) {}
    public record Options(List<AccountOption> accounts, String supportAccount, String token) {}
    public record Author(long id, String name) {}
    public record Request(long recipient, Long board, String account, BigDecimal amount, String message, String requestKey) {}
    public record Receipt(long transactionId, boolean repeated) {}
    public record Entry(long transactionId, String name, long amount, String message, LocalDateTime at) {}

    public Options options(Member me, String token) {
        var choices = accounts.findActiveByMember(me).stream()
                .filter(a -> a.getAccountType() == AccountType.DEPOSIT_WITHDRAWAL)
                .map(a -> new AccountOption(a.getAccount(), a.getName(), a.getAmount())).toList();
        return new Options(choices, found(em.find(Member.class, me.getId())).getSupportAccount(), token);
    }

    @Transactional
    public void configure(Member me, String account) {
        var owner = found(em.find(Member.class, me.getId(), LockModeType.PESSIMISTIC_WRITE));
        if (account != null) accounts.requirePayoutAccount(owner, account);
        approval.payout(owner, "후원 계좌 설정", owner.getSupportAccount(), account, 0);
        owner.receiveSupportIn(account);
        events.publishEvent(new MemberChangedEvent(owner.getId()));
    }

    public Author author(Member me, long id, Long board) {
        var target = found(em.find(Member.class, id));
        checkRecipient(me, target, board, false);
        return new Author(id, target.getName());
    }

    private void checkRecipient(Member me, Member recipient, Long boardId, boolean lock) {
        require(!recipient.getId().equals(me.getId()), "본인에게 후원할 수 없습니다.");
        if (boardId == null) {
            allowed(visibility.canViewMember(recipient, me));
        } else {
            var post = lock ? boards.lockPublished(boardId) : boards.findById(boardId);
            allowed(post.getMember().getId().equals(recipient.getId()) && visibility.canViewBoard(post, me));
        }
        if (!recipient.acceptsSupport()) throw new BusinessStateException("현재 후원을 받지 않는 회원입니다.");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt send(Member me, Request request) {
        checkKey(request.requestKey());
        long amount = wholeWon(request.amount());
        checkAmount(amount);
        require(request.recipient() > 0 && request.recipient() != me.getId(), "다른 회원을 선택해 주세요.");
        String message = request.message() == null ? "" : request.message().strip();
        require(message.length() <= 80, "후원 메시지는 80자 이내로 입력해 주세요.");

        // Lock both members in a consistent order. A retry may use a different debit account.
        var members = em.createQuery("from member m where m.id in :ids order by m.id", Member.class)
                .setParameter("ids", List.of(me.getId(), request.recipient()))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        require(members.size() == 2, "후원할 회원을 찾을 수 없습니다.");
        var recipient = members.get(0).getId().equals(me.getId()) ? members.get(1) : members.get(0);
        var existing = em.createQuery("from SupportPayment s where s.sender=:me and s.requestKey=:key", SupportPayment.class)
                .setParameter("me", me).setParameter("key", request.requestKey()).getSingleResultOrNull();
        if (existing != null) {
            if (!existing.recipient.getId().equals(recipient.getId()) || !Objects.equals(existing.boardId, request.board())
                    || existing.payment.getAmount() != amount || !existing.message.equals(message)
                    || !existing.payment.getWithdrawalAccount().getAccount().equals(request.account()))
                throw new BusinessStateException("이미 다른 후원에 사용한 요청 번호입니다.");
            return new Receipt(existing.id, true);
        }

        checkRecipient(me, recipient, request.board(), true);
        var item = new SupportPayment();
        item.recipient = recipient;
        item.sender = me;
        item.boardId = request.board();
        item.requestKey = request.requestKey();
        item.message = message;
        item.payment = transfer.send(me, request.account(), recipient, recipient.getSupportAccount(),
                amount, PaymentPurpose.SUPPORT, "작성자 후원", request.requestKey() + ":" + request.board() + ":" + message);
        em.persist(item);
        transfer.alert(recipient, me.getName() + "님이 " + won(amount) + "을 후원했어요.", "support-received");
        transfer.alert(me, recipient.getName() + "님에게 " + won(amount) + "을 후원했어요.", "support-sent");
        return new Receipt(item.payment.getId(), false);
    }

    public List<Entry> history(Member me, boolean received, int page) {
        require(page >= 0 && page < Integer.MAX_VALUE / 20, "페이지 번호를 확인해 주세요.");
        String filter = received ? "s.recipient = :me" : "s.sender = :me";
        return em.createQuery("from SupportPayment s join fetch s.sender join fetch s.recipient join fetch s.payment "
                        + "where " + filter + " order by s.id desc", SupportPayment.class)
                .setParameter("me", me).setFirstResult(page * 20).setMaxResults(21).getResultList().stream()
                .map(s -> new Entry(s.id, (received ? s.sender : s.recipient).getName(),
                        s.payment.getAmount(), s.message, s.payment.getTransactionTime())).toList();
    }
}
