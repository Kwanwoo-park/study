package spring.study.admin.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.entity.AccountTransactionStatus;
import spring.study.common.time.ServiceTime;

import spring.study.admin.dto.Audit;
import spring.study.admin.dto.Audit.Difference;
import java.util.*;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class LedgerCheck {
    private final EntityManager em;
    private volatile Audit last;

    // Canceled originals and their reversing entries both participate in the signed sum.
    @Scheduled(cron = "0 10 3 * * *", zone = "Asia/Seoul")
    @Transactional(readOnly = true)
    public void check() {
        TypedQuery<Object[]> rows = em.createQuery("""
                select a.account, a.amount,
                  (select sum(t.amount) from AccountTransaction t where t.depositAccount=a and t.transactionStatus in :posted),
                  (select sum(t.amount + t.fee) from AccountTransaction t where t.withdrawalAccount=a and t.transactionStatus in :posted)
                from account a order by a.account
                """, Object[].class).setParameter("posted", List.of(AccountTransactionStatus.COMPLETED, AccountTransactionStatus.CANCELED));
        int checked = 0;
        int count = 0;
        ArrayList<Difference> differences = new ArrayList<>();
        try (Stream<Object[]> stream = rows.getResultStream()) {
            Iterator<Object[]> iterator = stream.iterator();
            while (iterator.hasNext()) {
                Object[] row = iterator.next();
                String number = (String) row[0];
                long balance = (long) row[1];
                long ledger = Math.subtractExact(row[2] == null ? 0 : (long)row[2], row[3] == null ? 0 : (long)row[3]);
                checked++;
                if (balance != ledger) {
                    count++;
                    if (differences.size() < 100)
                        differences.add(new Difference(number.substring(Math.max(0, number.length() - 4)), balance, ledger));
                }
            }
        }
        last = new Audit(ServiceTime.now(), checked, count, List.copyOf(differences));
    }

    public Audit latest() { return last; }
}
