package spring.study.payment;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.account.dto.AccountTransactionResponseDto;
import spring.study.account.component.TransactionAlerts;
import spring.study.studio.project.TemplateLibrary;
import spring.study.studio.project.TemplateStoreFacade;
import spring.study.account.entity.*;
import spring.study.account.repository.AccountRepository;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.board.component.BoardPurchases;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.chat.entity.ChatPoll;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.common.component.TransactionRunner;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.studio.social.RoomAccess;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static java.math.BigDecimal.valueOf;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({PaymentTransfer.class, SplitBillFacade.class, SupportFacade.class, RoomAccess.class,
        BoardPurchases.class, BoardService.class, AccountService.class, AccountTransactionService.class,
        TransactionRunner.class, VisibilityAccessPolicy.class, TemplateLibrary.class,
        TemplateStoreFacade.class, TransactionAlerts.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SocialPaymentTest {
    @MockitoBean PaymentApproval approval;
    @Autowired MemberRepository members;
    @Autowired TemplateLibrary templates;
    @Autowired TemplateStoreFacade store;
    @Autowired AccountRepository accounts;
    @Autowired AccountService accountService;
    @Autowired AccountTransactionService ledger;
    @Autowired SupportFacade support;
    @Autowired SplitBillFacade splits;
    @Autowired BoardService boards;
    @Autowired EntityManager em;
    @Autowired TransactionRunner tx;
    @MockitoBean NotificationService alerts;

    Member owner, payer, second, outsider;
    Account payout, source, other;
    ChatRoom room;

    @BeforeEach
    void prepare() {
        owner = member("작성자");
        payer = member("참여자");
        second = member("동료");
        outsider = member("외부 회원");
        payout = account(owner, 0);
        source = account(payer, 5000);
        other = account(second, 5000);
        room = tx.write(() -> {
            var chat = new ChatRoom(null, key(), "스터디", 3L);
            em.persist(chat);
            for (var m : List.of(owner, payer, second)) em.persist(new ChatRoomMember(m, chat));
            return chat;
        });
    }

    @Test
    void authorOptsInAndRetriesAreDistinctFromIntentionalRepeatSupport() throws Exception {
        var request = tip(key());
        assertThatThrownBy(() -> support.send(payer, request)).isInstanceOf(BusinessStateException.class);
        assertThatThrownBy(() -> support.configure(owner, source.getAccount())).isInstanceOf(BusinessStateException.class);
        support.configure(owner, payout.getAccount());
        assertThat(support.author(payer, owner.getId(), null).name()).isEqualTo("작성자");
        assertThat(support.options(owner, "x").supportAccount()).isEqualTo(payout.getAccount());
        assertThat(support.options(payer, "x").supportAccount()).isNull();
        var pair = together(() -> support.send(payer, request), () -> support.send(payer, request));
        assertThat(pair.get(0).transactionId()).isEqualTo(pair.get(1).transactionId());
        assertThat(pair).extracting(SupportFacade.Receipt::repeated).containsExactlyInAnyOrder(false, true);
        assertThat(balance(source)).isEqualTo(4500);
        assertThat(balance(payout)).isEqualTo(500);
        verify(alerts, times(2)).createUngrouped(any(), anyString(), eq(Group.TRAN), anyString());
        assertThatThrownBy(() -> support.send(payer, new SupportFacade.Request(owner.getId(), null,
                source.getAccount(), valueOf(600), "감사합니다", request.requestKey()))).isInstanceOf(BusinessStateException.class);
        support.send(payer, tip(key()));
        assertThat(balance(payout)).isEqualTo(1000);
        assertThat(support.history(payer, false, 0)).hasSize(2);
        assertThat(support.history(owner, true, 0)).extracting(SupportFacade.Entry::message).containsOnly("감사합니다");
        assertThat(support.history(outsider, true, 0)).isEmpty();
        var credit = new AccountTransactionResponseDto(ledger.findByAccount(payout, 0).getContent().get(0), owner);
        assertThat(credit.getPaymentPurpose()).isEqualTo(AccountTransaction.PaymentPurpose.SUPPORT);
        assertThat(credit.getWithdrawalAccount()).isNull();
        assertThat(credit.getBalanceAfterTransaction()).isNull();
        assertThat(credit.isCancelable()).isFalse();
        support.configure(owner, null);
        assertThatThrownBy(() -> support.send(payer, tip(key()))).isInstanceOf(BusinessStateException.class);
    }

    @Test
    void supportRequiresVisibleContentAndNeverBuysAPost() {
        support.configure(owner, payout.getAccount());
        var post = boards.save(Board.builder().member(owner).content("공개").build());
        support.send(payer, new SupportFacade.Request(owner.getId(), post.getId(), source.getAccount(), valueOf(100), "", key()));
        assertThatThrownBy(() -> support.author(payer, second.getId(), post.getId())).isInstanceOf(ResponseStatusException.class);
        post.setVisibility(CommonVisibility.PRIVATE);
        boards.save(post);
        assertThatThrownBy(() -> support.send(payer, new SupportFacade.Request(owner.getId(), post.getId(),
                source.getAccount(), valueOf(100), "", key()))).isInstanceOf(ResponseStatusException.class);
        var paid = Board.builder().member(owner).content("유료").build();
        paid.setPrice(100);
        var locked = boards.save(paid);
        assertThatThrownBy(() -> support.author(payer, owner.getId(), locked.getId())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> support.send(owner, tip(key()))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> support.send(payer, new SupportFacade.Request(owner.getId(), null, other.getAccount(),
                valueOf(100), "", key()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.send(payer, new SupportFacade.Request(owner.getId(), null, source.getAccount(),
                valueOf(6000), "", key()))).isInstanceOf(BusinessStateException.class);
        assertThat(balance(payout)).isEqualTo(100);
        assertThat(balance(other)).isEqualTo(5000);
    }

    @Test
    void privateAccountIsNeverPublishedAndFractionalAmountsAreRejected() {
        support.configure(owner, payout.getAccount());
        var author = members.findById(owner.getId()).orElseThrow();
        assertThat(author.acceptsSupport()).isTrue();
        var json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(author);
        assertThat(json).doesNotContain("supportAccount", payout.getAccount());
        var fraction = new java.math.BigDecimal("100.9");
        assertThatThrownBy(() -> support.send(payer, new SupportFacade.Request(owner.getId(), null, source.getAccount(),
                fraction, "", key()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> splits.create(owner, new SplitBillFacade.Create(room.getRoomId(), null, "회비",
                payout.getAccount(), fraction, List.of(payer.getId()), key()))).isInstanceOf(IllegalArgumentException.class);
        assertThat(balance(source)).isEqualTo(5000);
        assertThat(splits.list(payer, null, 0)).isEmpty();
    }

    @Test
    void closingAnEmptyPayoutAccountDisablesSupport() {
        support.configure(owner, payout.getAccount());
        accountService.deleteByAccount(payout.getAccount());
        assertThat(support.options(owner, "x").supportAccount()).isNull();
    }

    @Test
    void splitUsesConfirmedMembersRemainderAndExactlyOneChargePerPerson() throws Exception {
        var req = bill(List.of(payer.getId(), second.getId()));
        long id = splits.create(owner, req);
        assertThat(splits.create(owner, req)).isEqualTo(id);
        var summary = splits.detail(owner, id);
        assertThat(summary.headcount()).isEqualTo(3);
        assertThat(summary.amount()).isEqualTo(1200);
        assertThat(summary.ownShare()).isEqualTo(1202);
        assertThat(summary.participants()).hasSize(2);
        assertThat(splits.detail(payer, id).participants()).isEmpty();
        assertThat(splits.list(payer, null, 0)).hasSize(1);
        assertThat(splits.list(owner, room.getRoomId(), 0)).hasSize(1);
        assertThat(splits.list(outsider, null, 0)).isEmpty();
        assertThat(balance(payout)).isZero();
        var another = account(payer, 3000);
        var results = together(() -> splits.pay(payer, pay(id, source)), () -> splits.pay(payer, pay(id, another)));
        assertThat(results.get(0).transactionId()).isEqualTo(results.get(1).transactionId());
        assertThat(balance(source) + balance(another)).isEqualTo(6800);
        assertThat(balance(payout)).isEqualTo(1200);
        assertThat(splits.detail(payer, id).paid()).isTrue();
        assertThat(splits.detail(owner, id).paid()).isFalse();
        clearInvocations(alerts);
        assertThat(splits.remind(owner, id)).isEqualTo(1);
        verify(alerts).createUngrouped(argThat(m -> m.getId().equals(second.getId())), anyString(), eq(Group.TRAN), eq("split-" + id));
        assertThatThrownBy(() -> splits.remind(owner, id)).isInstanceOf(BusinessStateException.class);
        splits.pay(second, pay(id, other));
        assertThat(balance(payout)).isEqualTo(2400);
        assertThat(splits.detail(owner, id).paid()).isTrue();
        assertThat(ledger.findByAccount(payout, 0)).allSatisfy(tx ->
                assertThat(tx.getPaymentPurpose()).isEqualTo(AccountTransaction.PaymentPurpose.SPLIT));
    }

    @Test
    void unrelatedMembersAndFormerMembersCannotSeeOrPayAndClosePreservesPaidShares() {
        assertThatThrownBy(() -> splits.create(owner, bill(List.of(outsider.getId())))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.create(owner, bill(List.of(owner.getId())))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.create(owner, bill(List.of(payer.getId(), payer.getId())))).isInstanceOf(ResponseStatusException.class);
        long one = splits.create(owner, bill(List.of(payer.getId())));
        assertThatThrownBy(() -> splits.detail(second, one)).isInstanceOf(ResponseStatusException.class);
        assertThat(splits.list(second, null, 0)).isEmpty();
        assertThatThrownBy(() -> splits.pay(second, pay(one, other))).isInstanceOf(ResponseStatusException.class);
        long id = splits.create(owner, bill(List.of(payer.getId(), second.getId())));
        assertThatThrownBy(() -> splits.pay(payer, new SplitBillFacade.Pay(id, source.getAccount(), valueOf(1)))).isInstanceOf(BusinessStateException.class);
        assertThatThrownBy(() -> splits.pay(payer, pay(id, other))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> splits.close(second, id)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.remind(payer, id)).isInstanceOf(ResponseStatusException.class);
        splits.pay(payer, pay(id, source));
        splits.close(owner, id);
        assertThatThrownBy(() -> splits.pay(second, pay(id, other))).isInstanceOf(BusinessStateException.class);
        assertThat(balance(payout)).isEqualTo(1200);
        tx.write(() -> em.createQuery("delete from ChatRoomMember c where c.member=:m").setParameter("m", payer).executeUpdate());
        assertThatThrownBy(() -> splits.detail(payer, one)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.pay(payer, new SplitBillFacade.Pay(one, source.getAccount(), valueOf(1801)))).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void confirmedMeetingSuggestsOnlyYesAndDoesNotAuthorizeCharges() {
        var meeting = tx.write(() -> {
            var poll = new ChatPoll(room, "독서 모임", LocalDateTime.now(), List.of("아침", "저녁"));
            poll.confirm(0, LocalDateTime.now().plusDays(1));
            em.persist(poll);
            em.flush();
            em.createNativeQuery("insert into meeting_attendance (poll_id,member_id,answer) values (?,?,'YES')")
                    .setParameter(1, poll.getId()).setParameter(2, payer.getId()).executeUpdate();
            return poll.getId();
        });
        var preview = splits.room(owner, room.getRoomId(), meeting);
        assertThat(preview.members()).filteredOn(SplitBillFacade.Candidate::attending)
                .extracting(SplitBillFacade.Candidate::id).containsExactly(payer.getId());
        assertThatThrownBy(() -> splits.room(outsider, room.getRoomId(), meeting)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.room(owner, room.getRoomId(), -1L)).isInstanceOf(ResponseStatusException.class);
        assertThat(balance(source)).isEqualTo(5000);
    }

    @Test
    void failedNotificationRollsBackMoneyReceiptAndPaymentStatus() {
        support.configure(owner, payout.getAccount());
        long bill = splits.create(owner, bill(List.of(payer.getId(), second.getId())));
        doThrow(new IllegalStateException("test")).when(alerts).createUngrouped(any(), anyString(), any(), anyString());
        assertThatThrownBy(() -> support.send(payer, tip(key()))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> splits.pay(payer, pay(bill, source))).isInstanceOf(IllegalStateException.class);
        assertThat(support.history(payer, false, 0)).isEmpty();
        assertThat(splits.detail(payer, bill).paid()).isFalse();
        assertThat(ledger.findByAccount(source, 0)).isEmpty();
        assertThat(balance(source)).isEqualTo(5000);
        assertThat(balance(payout)).isZero();
    }

    @Test
    void paidEditionIsLockedAndConcurrentPurchasesSettleOnlyOnce() throws Exception {
        long id = templates.save(owner, null, new TemplateLibrary.Document("필사 노트", "- [x] 첫날", 0));
        var sale = new TemplateStoreFacade.Sale(valueOf(900), "매일 한 문장", payout.getAccount(), 0);
        store.publish(owner, id, sale);
        var summary = templates.list(owner).get(0);
        var link = UUID.fromString(summary.shareKey());
        var offer = templates.offer(payer, link);
        assertThat(offer.body()).isNull();
        assertThat(offer.locked()).isTrue();
        assertThat(offer.preview()).isEqualTo("매일 한 문장");
        assertThatThrownBy(() -> templates.shared(payer, link)).isInstanceOf(ResponseStatusException.class);
        assertThat(store.store(payer, "필사", 0)).extracting(TemplateStoreFacade.Listing::key).contains(link.toString());
        var request = new TemplateStoreFacade.Buy(source.getAccount(), valueOf(900));
        var pair = together(() -> store.buy(payer, link, request), () -> store.buy(payer, link, request));
        assertThat(pair.get(0).transactionId()).isEqualTo(pair.get(1).transactionId());
        assertThat(pair).extracting(TemplateStoreFacade.Receipt::alreadyPurchased).containsExactlyInAnyOrder(true, false);
        assertThat(balance(source)).isEqualTo(4100);
        assertThat(balance(payout)).isEqualTo(900);
        assertThat(ledger.findByAccount(source, 0).getContent().get(0).getPaymentPurpose())
                .isEqualTo(AccountTransaction.PaymentPurpose.TEMPLATE);
        assertThat(store.history(payer, false, 0)).hasSize(1);
        assertThat(store.history(owner, true, 0)).hasSize(1);
        assertThat(store.history(second, false, 0)).isEmpty();
        templates.save(owner, id, new TemplateLibrary.Document("새 버전", "수정", summary.revision()));
        templates.delete(owner, id);
        assertThat(templates.shared(payer, link).body()).isEqualTo("- [x] 첫날");
        assertThatThrownBy(() -> templates.offer(second, link)).isInstanceOf(ResponseStatusException.class);
        assertThat(store.buy(payer, link, request).alreadyPurchased()).isTrue();
        assertThat(balance(source)).isEqualTo(4100);
    }

    @Test
    void saleChecksAmountsAccountsAndRollsBackIfNotificationFails() {
        long id = templates.save(owner, null, new TemplateLibrary.Document("재무표", "본문", 0));
        assertThatThrownBy(() -> store.publish(owner, id, new TemplateStoreFacade.Sale(valueOf(2.9), "안내",
                payout.getAccount(), 0))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.publish(owner, id, new TemplateStoreFacade.Sale(valueOf(500), "안내",
                source.getAccount(), 0))).isInstanceOf(BusinessStateException.class);
        store.publish(owner, id, new TemplateStoreFacade.Sale(valueOf(500), "안내", payout.getAccount(), 0));
        var key = UUID.fromString(templates.list(owner).get(0).shareKey());
        var request = new TemplateStoreFacade.Buy(source.getAccount(), valueOf(500));
        assertThatThrownBy(() -> store.buy(owner, key, request)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> store.buy(second, key, request)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.buy(payer, key, new TemplateStoreFacade.Buy(source.getAccount(),valueOf(1))))
                .isInstanceOf(ResponseStatusException.class);
        doThrow(new IllegalStateException("test")).when(alerts).createNotification(any(), anyString(), eq(Group.TRAN), anyString());
        assertThatThrownBy(() -> store.buy(payer, key, request)).isInstanceOf(IllegalStateException.class);
        assertThat(store.history(payer, false, 0)).isEmpty();
        assertThat(balance(source)).isEqualTo(5000);
        assertThat(balance(payout)).isZero();
        assertThat(ledger.findByAccount(source, 0)).isEmpty();
    }

    @Test void payoutClosurePausesStoreAndReplacementPreservesTheLink() {
        long id = templates.save(owner,null,new TemplateLibrary.Document("휴업 테스트","본문",0));
        store.publish(owner,id,new TemplateStoreFacade.Sale(valueOf(300),"소개",payout.getAccount(),0));
        var t=templates.list(owner).get(0);
        var key=UUID.fromString(t.shareKey());
        accountService.deleteByAccount(payout.getAccount());
        assertThat(templates.list(owner).get(0).paused()).isTrue();
        assertThat(store.store(payer,"휴업 테스트",0)).isEmpty();
        assertThat(templates.offer(payer,key).paused()).isTrue();
        var replacement=account(owner,0);
        store.settlement(owner,id,new TemplateStoreFacade.Settlement(false,replacement.getAccount(),t.revision()));
        assertThat(templates.offer(payer,key).paused()).isFalse();
        assertThat(store.store(payer,"휴업 테스트",0)).hasSize(1);
    }

    @Test void priceOnlyRelistingKeepsEntitlementAndRefundsSettleExactlyOnce() {
        long id=templates.save(owner,null,new TemplateLibrary.Document("재판매","- [ ] 하루 @+0",0));
        store.publish(owner,id,new TemplateStoreFacade.Sale(valueOf(300),"소개",payout.getAccount(),0));
        var original=templates.list(owner).get(0);
        var key=UUID.fromString(original.shareKey());
        var payment=store.buy(payer,key,new TemplateStoreFacade.Buy(source.getAccount(),valueOf(300)));
        long order=payment.transactionId();
        templates.share(owner,id,new TemplateLibrary.Share(false,original.revision()));
        store.publish(owner,id,new TemplateStoreFacade.Sale(valueOf(500),"수정 소개",payout.getAccount(),
                templates.list(owner).get(0).revision()));
        var next=UUID.fromString(templates.list(owner).get(0).shareKey());
        assertThat(next).isNotEqualTo(key);
        assertThat(templates.offer(payer,next).purchased()).isTrue();
        assertThat(templates.preview(payer,null,next,spring.study.common.time.ServiceTime.today())).hasSize(1);
        assertThat(store.buy(payer,next,new TemplateStoreFacade.Buy(source.getAccount(),valueOf(500))).alreadyPurchased()).isTrue();
        assertThat(balance(source)).isEqualTo(4700);
        var review=new TemplateStoreFacade.Feedback(5,"추천");
        store.review(payer,order,review);
        assertThat(store.reviews(payer,next,0)).containsExactly(new TemplateStoreFacade.Review(5,"추천"));
        assertThatThrownBy(() -> store.review(second,order,review)).isInstanceOf(ResponseStatusException.class);
        var day=spring.study.common.time.ServiceTime.today();
        assertThat(store.sales(owner,day,day).total().revenue()).isEqualTo(300);
        templates.save(owner,id,new TemplateLibrary.Document("수정","다른 내용",templates.list(owner).get(0).revision()));
        assertThat(store.reviews(payer,key,0)).hasSize(1);
        assertThat(store.reviews(second,key,0)).isEmpty();
        templates.save(owner,id,new TemplateLibrary.Document("재판매","- [ ] 하루 @+0",templates.list(owner).get(0).revision()));
        store.publish(owner,id,new TemplateStoreFacade.Sale(valueOf(500),"수정 소개",payout.getAccount(),
                templates.list(owner).get(0).revision()));
        var restored=UUID.fromString(templates.list(owner).get(0).shareKey());
        assertThat(templates.offer(payer,restored).purchased()).isTrue();
        assertThat(store.history(payer,false,0).get(0).updateKey()).isNull();
        var request=new TemplateStoreFacade.Refund("REQUEST","오류",source.getAccount());
        store.refund(payer,order,request);
        store.refund(payer,order,new TemplateStoreFacade.Refund("CANCEL",null,null));
        store.refund(payer,order,request);
        store.refund(owner,order,new TemplateStoreFacade.Refund("DECLINE","추가 확인 필요",null));
        assertThat(store.refunds(payer,order).get(0).reason()).isEqualTo("추가 확인 필요");
        assertThatThrownBy(() -> store.refunds(second,order)).isInstanceOf(ResponseStatusException.class);
        store.refund(payer,order,request);
        var approve=new TemplateStoreFacade.Refund("APPROVE",null,payout.getAccount());
        assertThatThrownBy(() -> store.refund(second,order,approve)).isInstanceOf(ResponseStatusException.class);
        store.refund(owner,order,approve);
        assertThatThrownBy(() -> store.refund(owner,order,approve)).isInstanceOf(ResponseStatusException.class);
        assertThat(balance(source)).isEqualTo(5000);
        assertThat(balance(payout)).isZero();
        assertThat(store.sales(owner,day,day).total().refunds()).isEqualTo(300);
        assertThat(store.refunds(owner,order)).extracting(TemplateStoreFacade.RefundEvent::action)
                .containsExactly("APPROVE","REQUEST","DECLINE","REQUEST","CANCEL","REQUEST");
        assertThat(store.reviews(payer,restored,0)).isEmpty();
        assertThat(templates.offer(payer,restored).locked()).isTrue();
        assertThat(templates.offer(payer,restored).refunded()).isTrue();
        assertThat(templates.offer(payer,restored).body()).isNull();
        assertThat(store.store(payer,"재판매",0)).isEmpty();
        assertThat(store.store(second,"재판매",0)).hasSize(1);
        assertThatThrownBy(() -> store.buy(payer,restored,new TemplateStoreFacade.Buy(source.getAccount(),valueOf(500))))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(balance(source)).isEqualTo(5000);
        assertThatThrownBy(() -> templates.shared(payer,key)).isInstanceOf(ResponseStatusException.class);
    }

    private SupportFacade.Request tip(String key) {
        return new SupportFacade.Request(owner.getId(), null, source.getAccount(), valueOf(500), "감사합니다", key);
    }

    private SplitBillFacade.Create bill(List<Long> participants) {
        return new SplitBillFacade.Create(room.getRoomId(), null, "식비", payout.getAccount(), valueOf(3602), participants, key());
    }

    private SplitBillFacade.Pay pay(long id, Account debit) {
        return new SplitBillFacade.Pay(id, debit.getAccount(), valueOf(1200));
    }

    private <T> List<T> together(Callable<T> a, Callable<T> b) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var gate = new CyclicBarrier(2);
        try {
            var x = pool.submit(() -> { gate.await(5, TimeUnit.SECONDS); return a.call(); });
            var y = pool.submit(() -> { gate.await(5, TimeUnit.SECONDS); return b.call(); });
            return List.of(x.get(15, TimeUnit.SECONDS), y.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private String key() { return UUID.randomUUID().toString(); }

    private Member member(String name) {
        String key = key();
        return members.save(Member.builder().email(key + "@example.test").name(name).phone(key)
                .birth("2000-01-01").role(Role.USER).profile("profile.png").pwd("unused").build());
    }

    private long balance(Account a) { return accounts.findById(a.getAccount()).orElseThrow().getAmount(); }

    private Account account(Member member, long amount) {
        return accounts.save(Account.builder().account("919" + Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits()))
                .amount(amount).member(member).name("모의 계좌").accountType(AccountType.DEPOSIT_WITHDRAWAL).build());
    }
}
