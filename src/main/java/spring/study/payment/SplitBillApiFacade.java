package spring.study.payment;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.entity.AccountTransaction.PaymentPurpose;
import spring.study.account.service.AccountService;
import spring.study.chat.entity.ChatPoll;
import spring.study.chat.entity.ChatRoom;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.studio.social.RoomAccess;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static spring.study.payment.PaymentTransfer.*;
import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SplitBillApiFacade {
    private final EntityManager em;
    private final RoomAccess rooms;
    private final AccountService accounts;
    private final PaymentTransfer transfer;

    public record Candidate(long id, String name, boolean attending) {}
    public record Room(String name, String meeting, List<Candidate> members) {}
    public record Create(String room, Long meeting, String title, String account, BigDecimal total,
                         List<Long> members, String requestKey) {}
    public record Pay(long bill, String account, BigDecimal expectedAmount) {}
    public record Receipt(long transactionId, boolean repeated) {}
    public record Participant(String name, boolean paid, boolean active) {}
    public record Bill(long id, String room, String title, String owner, boolean mine, long total, int headcount,
                       long amount, long ownShare, boolean paid, boolean closed, LocalDateTime createdAt,
                       List<Participant> participants, boolean canRemind) {}

    public Room room(Member me, String code, Long meetingId) {
        ChatRoom room = rooms.room(me, code);
        ChatPoll meeting = meeting(room, meetingId);
        Set<Long> attending = meeting == null ? Set.of() : new HashSet<>(em.createQuery("""
                select a.member.id from MeetingAttendance a where a.poll=:poll and a.answer='YES'
                """, Long.class).setParameter("poll", meeting).getResultList());
        RoomAccess.RoomPeers directory = rooms.peers(room, me);
        List<Candidate> members = directory.peers().stream().sorted(Comparator.comparing(RoomAccess.Person::name))
                .map(p -> new Candidate(p.id(), p.name(), attending.contains(p.id()))).toList();
        return new Room(directory.title(), meeting == null ? null : meeting.getTitle(), members);
    }

    private ChatPoll meeting(ChatRoom room, Long id) {
        if (id == null) return null;
        return found(em.createQuery("from ChatPoll p where p.id=:id and p.room=:room and p.meetingAt is not null", ChatPoll.class)
                .setParameter("room", room).setParameter("id", id).getSingleResultOrNull());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long create(Member me, Create request) {
        checkKey(request.requestKey());
        String title = text(request.title(), 60);
        List<Long> members = request.members();
        require(members != null && !members.isEmpty() && members.size() <= 50
                        && members.stream().noneMatch(Objects::isNull) && !members.contains(me.getId())
                        && new HashSet<>(members).size() == members.size(), "본인을 제외한 참여자를 1~50명 선택해 주세요.");
        long total = wholeWon(request.total());
        require(total >= members.size() + 1L && total <= MAX_AMOUNT * (members.size() + 1L),
                "한 명당 1원부터 100만 원까지 나눌 수 있습니다.");
        ChatRoom room = rooms.lock(me, text(request.room(), 255));
        SplitBill existing = em.createQuery("from SplitBill b where b.owner=:me and b.requestKey=:key", SplitBill.class)
                .setParameter("me", me).setParameter("key", request.requestKey()).getSingleResultOrNull();
        if (existing != null) {
            List<Long> previous = existing.shares.stream().map(s -> s.member == null ? null : s.member.getId()).toList();
            if (!existing.room.getId().equals(room.getId()) || !Objects.equals(existing.meetingId, request.meeting())
                    || !existing.title.equals(title) || existing.total != total || !existing.payoutAccount.equals(request.account())
                    || previous.size() != members.size() || !previous.containsAll(members))
                throw new BusinessStateException("이미 다른 정산에 사용한 요청 번호입니다.");
            return existing.id;
        }
        meeting(room, request.meeting());
        List<Member> people = em.createQuery("""
                select c.member from ChatRoomMember c where c.room=:room and c.member.id in :ids order by c.member.id
                """, Member.class).setParameter("room", room).setParameter("ids", members).getResultList();
        require(people.size() == members.size() && people.stream().noneMatch(Member::isAccessBlocked),
                "현재 채팅방에 참여 중인 회원만 선택해 주세요.");
        accounts.requirePayoutAccount(me, request.account());
        SplitBill bill = new SplitBill();
        bill.owner = me;
        bill.createdAt = ServiceTime.now();
        bill.title = title;
        bill.payoutAccount = request.account();
        bill.requestKey = request.requestKey();
        bill.total = total;
        bill.headcount = people.size() + 1;
        bill.room = room;
        bill.meetingId = request.meeting();
        for (Member person : people) {
            SplitShare share = new SplitShare();
            share.bill = bill;
            share.member = person;
            bill.shares.add(share);
        }
        em.persist(bill);
        for (Member person : people) {
            transfer.alert(person, me.getName() + "님이 " + won(bill.each()) + " 정산을 요청했어요.", link(bill));
        }
        return bill.id;
    }

    private static String link(SplitBill bill) { return "split-" + bill.id; }

    // Restrict the list before pagination. Room membership alone does not give access to a bill.
    public List<Bill> list(Member me, String room, int page) {
        int offset = PaymentPage.offset(page);
        if (room != null) rooms.room(me, room);
        List<Long> ids = em.createQuery("""
                select b.id from SplitBill b where (:room is null or b.room.roomId=:room)
                and exists (select c.member.id from ChatRoomMember c where c.room=b.room and c.member=:me)
                and (b.owner=:me or exists (select s.id from SplitShare s where s.bill=b and s.member=:me))
                order by b.id desc
                """, Long.class).setParameter("room", room).setParameter("me", me)
                .setFirstResult(offset).setMaxResults(PaymentPage.FETCH_SIZE).getResultList();
        if (ids.isEmpty()) return List.of();
        return em.createQuery("""
                select b from SplitBill b join fetch b.room join fetch b.owner
                join fetch b.shares s left join fetch s.member where b.id in :ids order by b.id desc
                """, SplitBill.class).setParameter("ids", ids).getResultList().stream()
                .map(b -> view(b, me, null)).toList();
    }

    public Bill detail(Member me, long id) {
        SplitBill bill = found(em.find(SplitBill.class, id));
        rooms.room(me, bill.room.getRoomId());
        return view(bill, me, currentMembers(bill));
    }

    private Set<Long> currentMembers(SplitBill bill) {
        return new HashSet<>(em.createQuery("select m.member.id from ChatRoomMember m where m.room=:room", Long.class)
                .setParameter("room", bill.room).getResultList());
    }

    private static SplitShare myShare(SplitBill bill, Member me) {
        SplitShare share = bill.shares.stream().filter(s -> s.member != null && s.member.getId().equals(me.getId()))
                .findFirst().orElse(null);
        allowed(share != null);
        return share;
    }

    private static boolean canRemind(SplitBill bill) {
        return bill.remindedAt == null || bill.remindedAt.toLocalDate().isBefore(ServiceTime.today());
    }

    private Bill view(SplitBill bill, Member me, Set<Long> current) {
        boolean mine = bill.owner.getId().equals(me.getId());
        boolean paid = mine ? bill.shares.stream().allMatch(s -> s.payment != null) : myShare(bill, me).payment != null;
        boolean closed = bill.closedAt != null || (current != null && !current.contains(bill.owner.getId()));
        List<Participant> people = mine && current != null ? bill.shares.stream()
                .map(s -> new Participant(s.member == null ? "탈퇴한 회원" : s.member.getName(), s.payment != null,
                        s.member != null && current.contains(s.member.getId()))).toList() : List.of();
        return new Bill(bill.id, bill.room.getRoomId(), bill.title, bill.owner.getName(), mine, bill.total,
                bill.headcount, bill.each(), bill.ownShare(), paid, closed, bill.createdAt, people,
                mine && !paid && !closed && canRemind(bill) && people.stream().anyMatch(p -> p.active && !p.paid));
    }

    private SplitBill lock(Member me, long id) {
        String code = found(em.createQuery("select b.room.roomId from SplitBill b where b.id=:id", String.class)
                .setParameter("id", id).getSingleResultOrNull());
        rooms.lock(me, code);
        return found(em.find(SplitBill.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt pay(Member me, Pay request) {
        SplitBill bill = lock(me, request.bill());
        SplitShare share = myShare(bill, me);
        if (share.payment != null) return new Receipt(share.payment.getId(), true);
        if (bill.closedAt != null || !currentMembers(bill).contains(bill.owner.getId()))
            throw new BusinessStateException("종료된 정산입니다.");
        if (bill.each() != wholeWon(request.expectedAmount())) throw new BusinessStateException("정산 금액을 다시 확인해 주세요.");
        share.payment = transfer.send(me, request.account(), bill.owner, bill.payoutAccount,
                bill.each(), PaymentPurpose.SPLIT, "더치페이 #" + bill.id, String.valueOf(bill.id));
        transfer.alert(me, bill.owner.getName() + "님에게 " + won(bill.each()) + "을 정산했어요.", link(bill));
        transfer.alert(bill.owner, me.getName() + "님이 " + won(bill.each()) + "을 납부했어요.", link(bill));
        return new Receipt(share.payment.getId(), false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int remind(Member me, long id) {
        SplitBill bill = lock(me, id);
        allowed(bill.owner.getId().equals(me.getId()));
        if (bill.closedAt != null || !canRemind(bill)) throw new BusinessStateException("진행 중인 정산만 하루 한 번 알릴 수 있습니다.");
        Set<Long> current = currentMembers(bill);
        int sent = 0;
        for (SplitShare share : bill.shares) {
            if (share.payment != null || share.member == null || !current.contains(share.member.getId())) continue;
            transfer.alert(share.member, me.getName() + "님에게 정산할 " + won(bill.each()) + "이 남아 있어요.", link(bill));
            sent++;
        }
        require(sent > 0, "알림을 보낼 참여자가 없습니다.");
        bill.remindedAt = ServiceTime.now();
        return sent;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void close(Member me, long id) {
        SplitBill bill = lock(me, id);
        allowed(bill.owner.getId().equals(me.getId()));
        if (bill.closedAt != null || bill.shares.stream().allMatch(s -> s.payment != null)) return;
        bill.closedAt = ServiceTime.now();
        Set<Long> current = currentMembers(bill);
        for (SplitShare s : bill.shares) {
            if (s.member != null && s.payment == null && current.contains(s.member.getId()))
                transfer.alert(s.member, me.getName() + "님이 남은 정산 요청을 마감했어요.", link(bill));
        }
    }
}
