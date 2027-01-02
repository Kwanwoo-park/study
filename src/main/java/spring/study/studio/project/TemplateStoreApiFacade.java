package spring.study.studio.project;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransaction.PaymentPurpose;
import spring.study.account.service.AccountService;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.payment.PaymentTransfer;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@Service
@RequiredArgsConstructor
@Transactional
public class TemplateStoreApiFacade {
    private final EntityManager em;
    private final AccountService accounts;
    private final PaymentTransfer payments;
    private final TransactionAlerts alerts;
    private final spring.study.payment.PaymentApproval approval;

    public record Sale(BigDecimal price, String preview, String payoutAccount, long revision) {}
    public record Buy(String account, BigDecimal expectedPrice) {}
    public record Receipt(long transactionId, boolean alreadyPurchased) {}
    public record Listing(String key, String title, String preview, String seller, long price, boolean purchased, boolean own) {}
    public record Order(long transactionId, String key, String title, long price, LocalDateTime boughtAt,
                        Integer rating, String review, String refundReason, Long refundId, String updateKey) {}
    public record Settlement(boolean pause, String account, long revision) {}
    public record Review(int rating, String text) {}
    public record Feedback(int rating, String text) {}
    public record Refund(String action, String reason, String account) {}
    public record RefundEvent(String action, String reason, LocalDateTime happenedAt) {}
    public record Revenue(long sales, long revenue, long refunds) {}
    public record Product(String title, long sales, long revenue) {}
    public record Dashboard(Revenue total, List<Product> products) {}

    public void settlement(Member me, long id, Settlement change) {
        PlanTemplate t = found(em.find(PlanTemplate.class, id, LockModeType.PESSIMISTIC_WRITE));
        allowed(t.owner.getId().equals(me.getId()) && !me.isAccessBlocked());
        TemplateLibrary.checkRevision(t.revision, change.revision);
        require(t.price > 0, "판매 중인 템플릿을 선택해 주세요.");
        if (!change.pause) {
            accounts.requirePayoutAccount(me, change.account);
            approval.payout(me, "템플릿 정산 #" + id, t.payoutAccount, change.account, change.revision);
            t.payoutAccount = change.account;
        }
        t.paused = change.pause;
    }

    public void publish(Member me, long id, Sale input) {
        PlanTemplate t = found(em.find(PlanTemplate.class, id, LockModeType.PESSIMISTIC_WRITE));
        allowed(t.owner.getId().equals(me.getId()) && !me.isAccessBlocked());
        TemplateLibrary.checkRevision(t.revision, input.revision);
        require(t.price == 0, "가격을 바꾸려면 먼저 판매를 종료해 주세요.");
        TemplateLibrary.checkPublication(em,t);
        long price = PaymentTransfer.wholeWon(input.price);
        PaymentTransfer.checkAmount(price);
        accounts.requirePayoutAccount(me, input.payoutAccount);
        approval.payout(me, "템플릿 판매 #" + id + " · " + price + "원", t.payoutAccount, input.payoutAccount, input.revision);
        t.preview = text(input.preview, 120);
        t.price = price;
        t.payoutAccount = input.payoutAccount;
        // Never turn a previously free link into a payment request.
        t.shareKey = UUID.randomUUID().toString();
        if (t.versionKey == null) t.versionKey = t.shareKey;
        t.paused = false;
    }

    public Receipt buy(Member me, UUID key, Buy input) {
        // Serialize purchases of the same edition, including retries using another account.
        PlanTemplate t = em.createQuery("from PlanTemplate t where t.shareKey=:key", PlanTemplate.class)
                .setParameter("key", key.toString()).setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull();
        TemplatePurchase prior = em.createQuery("""
                from TemplatePurchase p where p.buyer=:me and (p.edition=:key or p.versionKey=:version)
                """, TemplatePurchase.class).setParameter("me", me).setParameter("key", key.toString())
                .setParameter("version", t == null ? null : t.versionKey).getSingleResultOrNull();
        if (prior != null) {
            require(prior.refundId == null, "환불한 버전은 다시 결제할 수 없어요.");
            return new Receipt(prior.transactionId, true);
        }
        found(t);
        allowed(!t.owner.getId().equals(me.getId()) && !me.isAccessBlocked());
        require(!t.paused, "판매가 일시 정지됐어요.");
        require(t.price > 0 && t.price == PaymentTransfer.wholeWon(input.expectedPrice), "가격이 변경됐어요. 다시 확인해 주세요.");
        AccountTransaction payment = payments.send(me, input.account, t.owner, t.payoutAccount, t.price,
                PaymentPurpose.TEMPLATE, "템플릿 구매 #" + t.id, t.shareKey);
        TemplatePurchase order = new TemplatePurchase();
        order.transactionId = payment.getId();
        order.sellerId = t.owner.getId();
        order.buyer = me;
        order.edition = t.shareKey;
        order.versionKey = t.versionKey;
        order.sourceId = t.id;
        order.title = t.title;
        order.body = t.body;
        order.price = t.price;
        order.boughtAt = ServiceTime.now();
        em.persist(order);
        em.flush();
        alerts.send(payment);
        return new Receipt(order.transactionId, false);
    }

    @Transactional(readOnly = true)
    public List<Listing> store(Member me, String query, int page) {
        require(page >= 0 && page < 10_000 && query.length() <= 80, "검색 범위를 확인해 주세요.");
        return em.createQuery("""
                select t.shareKey,t.title,t.preview,m.name,t.price,
                    case when p.transactionId is null then false else true end,
                    case when m=:me then true else false end
                from PlanTemplate t join t.owner m
                left join TemplatePurchase p on p.versionKey=t.versionKey and p.buyer=:me
                where t.price>0 and t.shareKey is not null and %s and m.role<>spring.study.member.entity.Role.DENIED
                and p.refundId is null and m.accountStatus<>spring.study.member.entity.MemberStatus.BANNED
                and (m.suspendedUntil is null or m.suspendedUntil<=:now or m.accountStatus<>spring.study.member.entity.MemberStatus.SUSPENDED)
                and (:q='' or locate(lower(:q),lower(t.title))>0 or locate(lower(:q),lower(t.preview))>0
                     or locate(lower(:q),lower(m.name))>0)
                order by t.id desc
                """.formatted(TemplateLibrary.READY), Listing.class).setParameter("me", me).setParameter("now", ServiceTime.now())
                .setParameter("q", query.strip()).setFirstResult(page * 20).setMaxResults(20).getResultList();
    }

    @Transactional(readOnly = true)
    public List<Order> history(Member me, boolean sales, int page) {
        require(page >= 0 && page < 10_000, "페이지를 확인해 주세요.");
        return em.createQuery("""
                select p.transactionId,p.edition,p.title,p.price,p.boughtAt,p.rating,p.review,p.refundReason,p.refundId,
                       case when t.versionKey<>p.versionKey and t.price>0 and %s
                            and not exists (select n.transactionId from TemplatePurchase n
                                            where n.buyer=p.buyer and n.versionKey=t.versionKey)
                            then t.shareKey else null end
                from TemplatePurchase p left join PlanTemplate t on t.id=p.sourceId
                where
                """.formatted(TemplateLibrary.READY) + (sales ? "p.sellerId=:id" : "p.buyer.id=:id") + " order by p.transactionId desc", Order.class)
                .setParameter("id", me.getId()).setFirstResult(page * 20).setMaxResults(20).getResultList();
    }
    private TemplatePurchase order(long id) {
        return found(em.find(TemplatePurchase.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    public void review(Member me, long id, Feedback input) {
        TemplatePurchase p = order(id);
        allowed(p.buyer.getId().equals(me.getId()) && p.refundId == null);
        require(input.rating >= 0 && input.rating <= 5, "별점을 확인해 주세요.");
        p.rating = input.rating == 0 ? null : input.rating;
        p.review = input.rating == 0 ? null : text(input.text, 400);
    }

    @Transactional(readOnly = true)
    public List<Review> reviews(Member me, UUID key, int page) {
        require(page >= 0 && page < 10000, "페이지를 확인해 주세요.");
        return em.createQuery("""
                select p.rating,p.review from TemplatePurchase p
                where p.rating is not null and p.refundId is null and (
                    exists (select t.id from PlanTemplate t where t.versionKey=p.versionKey and t.shareKey=:key and t.price>0)
                    or exists (select b.transactionId from TemplatePurchase b where b.buyer=:me and b.edition=:key
                               and b.refundId is null and b.versionKey=p.versionKey))
                order by p.transactionId desc
                """, Review.class).setParameter("key",key.toString()).setParameter("me",me)
                .setFirstResult(page*20).setMaxResults(20).getResultList();
    }

    @Transactional(readOnly = true)
    public List<RefundEvent> refunds(Member me, long id) {
        TemplatePurchase order = found(em.find(TemplatePurchase.class,id));
        allowed(order.buyer.getId().equals(me.getId()) || me.getId().equals(order.sellerId));
        return em.createQuery("""
                select e.action,e.reason,e.happenedAt from TemplateRefundEvent e where e.purchase=:p order by e.id desc
                """, RefundEvent.class).setParameter("p",order).getResultList();
    }

    public void refund(Member me, long id, Refund request) {
        TemplatePurchase p = order(id);
        boolean buyer = p.buyer.getId().equals(me.getId());
        boolean seller = me.getId().equals(p.sellerId);
        allowed(buyer || seller);
        require(p.refundId == null, "이미 환불한 거래예요.");
        if ("REQUEST".equals(request.action)) {
            allowed(buyer);
            require(p.sellerId != null, "판매자 탈퇴로 요청할 수 없어요.");
            require(p.refundAccount == null, "이미 환불을 요청했어요.");
            accounts.requirePayoutAccount(me, request.account);
            p.refundAccount = request.account;
            p.refundReason = text(request.reason, 200);
            em.persist(new TemplateRefundEvent(p,"REQUEST",p.refundReason));
            payments.alert(em.getReference(Member.class,p.sellerId), "템플릿 환불 요청이 도착했어요. 거래번호 " + id, "template-sales");
            return;
        }
        require(p.refundAccount != null, "환불 요청이 없어요.");
        String reason = null;
        if ("APPROVE".equals(request.action)) {
            allowed(seller);
            AccountTransaction transfer = payments.send(me, request.account, p.buyer, p.refundAccount, p.price,
                    PaymentPurpose.TEMPLATE_REFUND, "템플릿 환불 #" + id, String.valueOf(id));
            p.refundId = transfer.getId();
            p.rating = null;
            p.review = null;
            alerts.send(transfer);
            payments.alert(p.buyer, "템플릿 환불이 승인됐어요. 거래번호 " + id, "template-orders");
        } else if ("DECLINE".equals(request.action)) {
            allowed(seller);
            reason = text(request.reason,200);
            payments.alert(p.buyer, "템플릿 환불이 거절됐어요. 구매 내역에서 사유를 확인하세요. 거래번호 " + id, "template-orders");
        } else {
            allowed("CANCEL".equals(request.action) && buyer);
            if (p.sellerId != null) payments.alert(em.getReference(Member.class,p.sellerId),
                    "템플릿 환불 요청이 취소됐어요. 거래번호 " + id, "template-sales");
        }
        em.persist(new TemplateRefundEvent(p,request.action,reason));
        p.refundAccount = null;
        p.refundReason = null;
    }

    @Transactional(readOnly = true)
    public Dashboard sales(Member me, java.time.LocalDate from, java.time.LocalDate to) {
        require(!to.isBefore(from) && to.getYear() < 10000, "조회 기간을 확인해 주세요.");
        List<Object[]> orders = em.createQuery("""
                select p.sourceId, max(p.title), count(p), sum(p.price),
                    sum(case when p.refundId is null then 0 else p.price end),
                    sum(case when p.refundId is null then 0 else 1 end)
                from TemplatePurchase p where p.sellerId=:id and p.boughtAt>=:from and p.boughtAt<:until
                group by p.sourceId
                """, Object[].class).setParameter("id",me.getId()).setParameter("from",from.atStartOfDay())
                .setParameter("until",to.plusDays(1).atStartOfDay()).getResultList();
        long count=0, revenue=0, refunds=0;
        ArrayList<Product> products = new ArrayList<>();
        for (Object[] row : orders) {
            long n=(Long)row[2]-(Long)row[5], net=(Long)row[3]-(Long)row[4];
            products.add(new Product((String)row[1], n, net));
            count+=n;
            revenue+=net;
            refunds+=(Long)row[4];
        }
        return new Dashboard(new Revenue(count,revenue,refunds),products);
    }
}
