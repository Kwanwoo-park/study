package spring.study.payment;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.H2JpaTest;
import spring.study.account.dto.AccountTransactionResponseDto;
import spring.study.account.component.TransactionAlerts;
import spring.study.studio.project.TemplateLibrary;
import spring.study.studio.project.TemplateStoreApiFacade;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static java.math.BigDecimal.valueOf;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static spring.study.payment.PaymentTestSupport.together;

@H2JpaTest
@Import({PaymentTransfer.class, SplitBillApiFacade.class, SupportApiFacade.class, RoomAccess.class,
        BoardPurchases.class, BoardService.class, AccountService.class, AccountTransactionService.class,
        TransactionRunner.class, VisibilityAccessPolicy.class, TemplateLibrary.class,
        TemplateStoreApiFacade.class, TransactionAlerts.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SocialPaymentTest {
    @MockitoBean PaymentApproval approval;
    @Autowired MemberRepository members;
    @Autowired TemplateLibrary templates;
    @Autowired TemplateStoreApiFacade store;
    @Autowired AccountRepository accounts;
    @Autowired AccountService accountService;
    @Autowired AccountTransactionService ledger;
    @Autowired SupportApiFacade support;
    @Autowired SplitBillApiFacade splits;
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
            ChatRoom chat = new ChatRoom(null, key(), "스터디", 3L);
            em.persist(chat);
            for (Member m : List.of(owner, payer, second)) em.persist(new ChatRoomMember(m, chat));
            return chat;
        });
    }

    @Test
    void authorOptsInAndRetriesAreDistinctFromIntentionalRepeatSupport() throws Exception {
        SupportApiFacade.Request request = tip(key());
        assertThatThrownBy(() -> support.send(payer, request)).isInstanceOf(BusinessStateException.class);
        assertThatThrownBy(() -> support.configure(owner, source.getAccount())).isInstanceOf(BusinessStateException.class);
        support.configure(owner, payout.getAccount());
        assertThat(support.author(payer, owner.getId(), null).name()).isEqualTo("작성자");
        assertThat(support.options(owner, "x").supportAccount()).isEqualTo(payout.getAccount());
        assertThat(support.options(payer, "x").supportAccount()).isNull();
        List<SupportApiFacade.Receipt> pair = together(() -> support.send(payer, request), () -> support.send(payer, request));
        assertThat(pair.get(0).transactionId()).isEqualTo(pair.get(1).transactionId());
        assertThat(pair).extracting(SupportApiFacade.Receipt::repeated).containsExactlyInAnyOrder(false, true);
        assertThat(balance(source)).isEqualTo(4500);
        assertThat(balance(payout)).isEqualTo(500);
        verify(alerts, times(2)).createUngrouped(any(), anyString(), eq(Group.TRAN), anyString());
        assertThatThrownBy(() -> support.send(payer, new SupportApiFacade.Request(owner.getId(), null,
                source.getAccount(), valueOf(600), "감사합니다", request.requestKey()))).isInstanceOf(BusinessStateException.class);
        support.send(payer, tip(key()));
        assertThat(balance(payout)).isEqualTo(1000);
        assertThat(support.history(payer, false, 0)).hasSize(2);
        assertThat(support.history(owner, true, 0)).extracting(SupportApiFacade.Entry::message).containsOnly("감사합니다");
        assertThat(support.history(outsider, true, 0)).isEmpty();
        AccountTransactionResponseDto credit = new AccountTransactionResponseDto(
                ledger.findByAccount(payout, 0).getContent().get(0), owner);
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
        Board post = boards.save(Board.builder().member(owner).content("공개").build());
        support.send(payer, new SupportApiFacade.Request(owner.getId(), post.getId(), source.getAccount(), valueOf(100), "", key()));
        assertThatThrownBy(() -> support.author(payer, second.getId(), post.getId())).isInstanceOf(ResponseStatusException.class);
        post.setVisibility(CommonVisibility.PRIVATE);
        boards.save(post);
        assertThatThrownBy(() -> support.send(payer, new SupportApiFacade.Request(owner.getId(), post.getId(),
                source.getAccount(), valueOf(100), "", key()))).isInstanceOf(ResponseStatusException.class);
        Board paid = Board.builder().member(owner).content("유료").build();
        paid.setPrice(100);
        Board locked = boards.save(paid);
        assertThatThrownBy(() -> support.author(payer, owner.getId(), locked.getId())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> support.send(owner, tip(key()))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> support.send(payer, new SupportApiFacade.Request(owner.getId(), null, other.getAccount(),
                valueOf(100), "", key()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> support.send(payer, new SupportApiFacade.Request(owner.getId(), null, source.getAccount(),
                valueOf(6000), "", key()))).isInstanceOf(BusinessStateException.class);
        assertThat(balance(payout)).isEqualTo(100);
        assertThat(balance(other)).isEqualTo(5000);
    }

    @Test
    void privateAccountIsNeverPublishedAndFractionalAmountsAreRejected() {
        support.configure(owner, payout.getAccount());
        Member author = members.findById(owner.getId()).orElseThrow();
        assertThat(author.acceptsSupport()).isTrue();
        String json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(author);
        assertThat(json).doesNotContain("supportAccount", payout.getAccount());
        BigDecimal fraction = new BigDecimal("100.9");
        assertThatThrownBy(() -> support.send(payer, new SupportApiFacade.Request(owner.getId(), null, source.getAccount(),
                fraction, "", key()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> splits.create(owner, new SplitBillApiFacade.Create(room.getRoomId(), null, "회비",
                payout.getAccount(), fraction, List.of(payer.getId()), key()))).isInstanceOf(IllegalArgumentException.class);
        assertThat(balance(source)).isEqualTo(5000);
        assertThat(splits.list(payer, null, 0)).isEmpty();
    }

    @Test
    void splitUsesConfirmedMembersRemainderAndExactlyOneChargePerPerson() throws Exception {
        SplitBillApiFacade.Create req = bill(List.of(payer.getId(), second.getId()));
        long id = splits.create(owner, req);
        assertThat(splits.create(owner, req)).isEqualTo(id);
        SplitBillApiFacade.Bill summary = splits.detail(owner, id);
        assertThat(summary.headcount()).isEqualTo(3);
        assertThat(summary.amount()).isEqualTo(1200);
        assertThat(summary.ownShare()).isEqualTo(1202);
        assertThat(summary.participants()).hasSize(2);
        assertThat(splits.detail(payer, id).participants()).isEmpty();
        assertThat(splits.list(payer, null, 0)).hasSize(1);
        assertThat(splits.list(owner, room.getRoomId(), 0)).hasSize(1);
        assertThat(splits.list(outsider, null, 0)).isEmpty();
        assertThat(balance(payout)).isZero();
        Account another = account(payer, 3000);
        List<SplitBillApiFacade.Receipt> results = together(() -> splits.pay(payer, pay(id, source)),
                () -> splits.pay(payer, pay(id, another)));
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
        assertThatThrownBy(() -> splits.pay(payer, new SplitBillApiFacade.Pay(id, source.getAccount(), valueOf(1)))).isInstanceOf(BusinessStateException.class);
        assertThatThrownBy(() -> splits.pay(payer, pay(id, other))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> splits.close(second, id)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.remind(payer, id)).isInstanceOf(ResponseStatusException.class);
        splits.pay(payer, pay(id, source));
        splits.close(owner, id);
        assertThatThrownBy(() -> splits.pay(second, pay(id, other))).isInstanceOf(BusinessStateException.class);
        assertThat(balance(payout)).isEqualTo(1200);
        tx.write(() -> em.createQuery("delete from ChatRoomMember c where c.member=:m").setParameter("m", payer).executeUpdate());
        assertThatThrownBy(() -> splits.detail(payer, one)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.pay(payer, new SplitBillApiFacade.Pay(one, source.getAccount(), valueOf(1801)))).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void confirmedMeetingSuggestsOnlyYesAndDoesNotAuthorizeCharges() {
        Long meeting = tx.write(() -> {
            ChatPoll poll = new ChatPoll(room, "독서 모임", LocalDateTime.now(), List.of("아침", "저녁"));
            poll.confirm(0, LocalDateTime.now().plusDays(1));
            em.persist(poll);
            em.flush();
            em.createNativeQuery("insert into meeting_attendance (poll_id,member_id,answer) values (?,?,'YES')")
                    .setParameter(1, poll.getId()).setParameter(2, payer.getId()).executeUpdate();
            return poll.getId();
        });
        SplitBillApiFacade.Room preview = splits.room(owner, room.getRoomId(), meeting);
        assertThat(preview.members()).filteredOn(SplitBillApiFacade.Candidate::attending)
                .extracting(SplitBillApiFacade.Candidate::id).containsExactly(payer.getId());
        assertThatThrownBy(() -> splits.room(outsider, room.getRoomId(), meeting)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.room(owner, room.getRoomId(), -1L)).isInstanceOf(ResponseStatusException.class);
        assertThat(balance(source)).isEqualTo(5000);
    }

    @Test
    void historiesUseTheExtraRowOnlyToSignalMoreResults() {
        var entries = java.util.stream.IntStream.rangeClosed(1, 21).boxed().toList();
        var firstPage = entries.subList(0, 20);
        assertThat(PaymentPage.fields(firstPage)).containsEntry("more", false);
        assertThat(PaymentPage.fields(entries)).containsEntry("items", firstPage).containsEntry("more", true);
        assertThat(PaymentPage.offset(1)).isEqualTo(firstPage.size());
        assertThatThrownBy(() -> support.history(owner, true, -1)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> splits.list(payer, null, Integer.MAX_VALUE)).isInstanceOf(ResponseStatusException.class);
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
        assertPaymentRolledBack();
    }

    @Test
    void paidEditionIsLockedAndConcurrentPurchasesSettleOnlyOnce() throws Exception {
        long id = templates.save(owner, null, new TemplateLibrary.Document("필사 노트", "- [x] 첫날", 0));
        TemplateStoreApiFacade.Sale sale = new TemplateStoreApiFacade.Sale(valueOf(900), "매일 한 문장", payout.getAccount(), 0);
        store.publish(owner, id, sale);
        TemplateLibrary.Summary summary = templates.list(owner).get(0);
        UUID link = UUID.fromString(summary.shareKey());
        TemplateLibrary.Offer offer = templates.offer(payer, link);
        assertThat(offer.body()).isNull();
        assertThat(offer.locked()).isTrue();
        assertThat(offer.preview()).isEqualTo("매일 한 문장");
        assertThatThrownBy(() -> templates.shared(payer, link)).isInstanceOf(ResponseStatusException.class);
        assertThat(store.store(payer, "필사", 0)).extracting(TemplateStoreApiFacade.Listing::key).contains(link.toString());
        TemplateStoreApiFacade.Buy request = new TemplateStoreApiFacade.Buy(source.getAccount(), valueOf(900));
        List<TemplateStoreApiFacade.Receipt> pair = together(() -> store.buy(payer, link, request),
                () -> store.buy(payer, link, request));
        assertThat(pair.get(0).transactionId()).isEqualTo(pair.get(1).transactionId());
        assertThat(pair).extracting(TemplateStoreApiFacade.Receipt::alreadyPurchased).containsExactlyInAnyOrder(true, false);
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
        assertThatThrownBy(() -> store.publish(owner, id, new TemplateStoreApiFacade.Sale(valueOf(2.9), "안내",
                payout.getAccount(), 0))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.publish(owner, id, new TemplateStoreApiFacade.Sale(valueOf(500), "안내",
                source.getAccount(), 0))).isInstanceOf(BusinessStateException.class);
        store.publish(owner, id, new TemplateStoreApiFacade.Sale(valueOf(500), "안내", payout.getAccount(), 0));
        UUID key = UUID.fromString(templates.list(owner).get(0).shareKey());
        TemplateStoreApiFacade.Buy request = new TemplateStoreApiFacade.Buy(source.getAccount(), valueOf(500));
        assertThatThrownBy(() -> store.buy(owner, key, request)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> store.buy(second, key, request)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.buy(payer, key, new TemplateStoreApiFacade.Buy(source.getAccount(),valueOf(1))))
                .isInstanceOf(ResponseStatusException.class);
        doThrow(new IllegalStateException("test")).when(alerts).createNotification(any(), anyString(), eq(Group.TRAN), anyString());
        assertThatThrownBy(() -> store.buy(payer, key, request)).isInstanceOf(IllegalStateException.class);
        assertThat(store.history(payer, false, 0)).isEmpty();
        assertPaymentRolledBack();
    }

    private void assertPaymentRolledBack() {
        assertThat(balance(source)).isEqualTo(5000);
        assertThat(balance(payout)).isZero();
        assertThat(ledger.findByAccount(source, 0)).isEmpty();
    }

    @Test
    void payoutClosureDisablesSupportAndPausesTheStoreUntilReplacement() {
        support.configure(owner, payout.getAccount());
        long id = templates.save(owner,null,new TemplateLibrary.Document("휴업 테스트","본문",0));
        store.publish(owner,id,new TemplateStoreApiFacade.Sale(valueOf(300),"소개",payout.getAccount(),0));
        TemplateLibrary.Summary t = templates.list(owner).get(0);
        UUID key = UUID.fromString(t.shareKey());
        accountService.deleteByAccount(payout.getAccount());
        assertThat(support.options(owner, "x").supportAccount()).isNull();
        assertThat(templates.list(owner).get(0).paused()).isTrue();
        assertThat(store.store(payer,"휴업 테스트",0)).isEmpty();
        assertThat(templates.offer(payer,key).paused()).isTrue();
        Account replacement = account(owner,0);
        store.settlement(owner,id,new TemplateStoreApiFacade.Settlement(false,replacement.getAccount(),t.revision()));
        assertThat(templates.offer(payer,key).paused()).isFalse();
        assertThat(store.store(payer,"휴업 테스트",0)).hasSize(1);
    }

    @Test void priceOnlyRelistingKeepsEntitlementAndRefundsSettleExactlyOnce() {
        long id=templates.save(owner,null,new TemplateLibrary.Document("재판매","- [ ] 하루 @+0",0));
        store.publish(owner,id,new TemplateStoreApiFacade.Sale(valueOf(300),"소개",payout.getAccount(),0));
        TemplateLibrary.Summary original = templates.list(owner).get(0);
        UUID key = UUID.fromString(original.shareKey());
        TemplateStoreApiFacade.Receipt payment = store.buy(
                payer,key,new TemplateStoreApiFacade.Buy(source.getAccount(),valueOf(300)));
        long order=payment.transactionId();
        templates.share(owner,id,new TemplateLibrary.Share(false,original.revision()));
        store.publish(owner,id,new TemplateStoreApiFacade.Sale(valueOf(500),"수정 소개",payout.getAccount(),
                templates.list(owner).get(0).revision()));
        UUID next = UUID.fromString(templates.list(owner).get(0).shareKey());
        assertThat(next).isNotEqualTo(key);
        assertThat(templates.offer(payer,next).purchased()).isTrue();
        assertThat(templates.preview(payer,null,next,spring.study.common.time.ServiceTime.today())).hasSize(1);
        assertThat(store.buy(payer,next,new TemplateStoreApiFacade.Buy(source.getAccount(),valueOf(500))).alreadyPurchased()).isTrue();
        assertThat(balance(source)).isEqualTo(4700);
        TemplateStoreApiFacade.Feedback review = new TemplateStoreApiFacade.Feedback(5,"추천");
        store.review(payer,order,review);
        assertThat(store.reviews(payer,next,0)).containsExactly(new TemplateStoreApiFacade.Review(5,"추천"));
        assertThatThrownBy(() -> store.review(second,order,review)).isInstanceOf(ResponseStatusException.class);
        LocalDate day = spring.study.common.time.ServiceTime.today();
        assertThat(store.sales(owner,day,day).total().revenue()).isEqualTo(300);
        templates.save(owner,id,new TemplateLibrary.Document("수정","다른 내용",templates.list(owner).get(0).revision()));
        assertThat(store.reviews(payer,key,0)).hasSize(1);
        assertThat(store.reviews(second,key,0)).isEmpty();
        templates.save(owner,id,new TemplateLibrary.Document("재판매","- [ ] 하루 @+0",templates.list(owner).get(0).revision()));
        store.publish(owner,id,new TemplateStoreApiFacade.Sale(valueOf(500),"수정 소개",payout.getAccount(),
                templates.list(owner).get(0).revision()));
        UUID restored = UUID.fromString(templates.list(owner).get(0).shareKey());
        assertThat(templates.offer(payer,restored).purchased()).isTrue();
        assertThat(store.history(payer,false,0).get(0).updateKey()).isNull();
        TemplateStoreApiFacade.Refund request = new TemplateStoreApiFacade.Refund("REQUEST","오류",source.getAccount());
        store.refund(payer,order,request);
        store.refund(payer,order,new TemplateStoreApiFacade.Refund("CANCEL",null,null));
        store.refund(payer,order,request);
        store.refund(owner,order,new TemplateStoreApiFacade.Refund("DECLINE","추가 확인 필요",null));
        assertThat(store.refunds(payer,order).get(0).reason()).isEqualTo("추가 확인 필요");
        assertThatThrownBy(() -> store.refunds(second,order)).isInstanceOf(ResponseStatusException.class);
        store.refund(payer,order,request);
        TemplateStoreApiFacade.Refund approve = new TemplateStoreApiFacade.Refund("APPROVE",null,payout.getAccount());
        assertThatThrownBy(() -> store.refund(second,order,approve)).isInstanceOf(ResponseStatusException.class);
        store.refund(owner,order,approve);
        assertThatThrownBy(() -> store.refund(owner,order,approve)).isInstanceOf(ResponseStatusException.class);
        assertThat(balance(source)).isEqualTo(5000);
        assertThat(balance(payout)).isZero();
        assertThat(store.sales(owner,day,day).total().refunds()).isEqualTo(300);
        assertThat(store.refunds(owner,order)).extracting(TemplateStoreApiFacade.RefundEvent::action)
                .containsExactly("APPROVE","REQUEST","DECLINE","REQUEST","CANCEL","REQUEST");
        assertThat(store.reviews(payer,restored,0)).isEmpty();
        TemplateLibrary.Offer refunded = templates.offer(payer, restored);
        assertThat(refunded.locked()).isTrue();
        assertThat(refunded.refunded()).isTrue();
        assertThat(refunded.body()).isNull();
        assertThat(store.store(payer,"재판매",0)).isEmpty();
        assertThat(store.store(second,"재판매",0)).hasSize(1);
        assertThatThrownBy(() -> store.buy(payer,restored,new TemplateStoreApiFacade.Buy(source.getAccount(),valueOf(500))))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(balance(source)).isEqualTo(5000);
        assertThatThrownBy(() -> templates.shared(payer,key)).isInstanceOf(ResponseStatusException.class);
    }

    private SupportApiFacade.Request tip(String key) {
        return new SupportApiFacade.Request(owner.getId(), null, source.getAccount(), valueOf(500), "감사합니다", key);
    }

    private SplitBillApiFacade.Create bill(List<Long> participants) {
        return new SplitBillApiFacade.Create(room.getRoomId(), null, "식비", payout.getAccount(), valueOf(3602), participants, key());
    }

    private SplitBillApiFacade.Pay pay(long id, Account debit) {
        return new SplitBillApiFacade.Pay(id, debit.getAccount(), valueOf(1200));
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
