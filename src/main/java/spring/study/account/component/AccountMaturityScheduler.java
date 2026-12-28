package spring.study.account.component;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import spring.study.account.service.AccountService;

import java.time.LocalDateTime;
import java.util.List;

@lombok.extern.slf4j.Slf4j
@Component
@RequiredArgsConstructor
public class AccountMaturityScheduler {
    private final AccountService accountService;

    @Scheduled(cron = "${study.account.maturity-cron:0 0 * * * *}")
    public void markMaturedAccounts() {
        LocalDateTime now = LocalDateTime.now();
        String after = "";
        int size = 100;
        while (true) {
            List<String> due = accountService.dueForMaturity(now, after, size);
            for (String number : due) {
                try {
                    accountService.markMatured(number, now);
                } catch (RuntimeException error) {
                    log.warn("계좌 만기 처리 실패, 다음 실행에서 재시도합니다", error);
                }
            }
            if (due.size() < size) return;
            after = due.get(due.size() - 1);
        }
    }
}
