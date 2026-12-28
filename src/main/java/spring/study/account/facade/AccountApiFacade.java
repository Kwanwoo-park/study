package spring.study.account.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.dto.AccountCreateRequestDto;
import spring.study.account.dto.AccountRequestDto;
import spring.study.account.dto.AccountSettlementResult;
import spring.study.account.dto.AccountTranDto;
import spring.study.account.dto.AccountTransactionCancellation;
import spring.study.account.dto.AccountTransactionResponseDto;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountStatus;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountTransactionType;
import spring.study.account.entity.AccountType;
import spring.study.account.entity.CancellationEligibility;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountService.LockedAccounts;
import spring.study.account.service.AccountTransactionService;
import spring.study.common.component.BusinessResponse;
import spring.study.common.component.TransactionRunner;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class AccountApiFacade {
    private final AccountService accountService;
    private final AccountTransactionService accountTransactions;
    private final TransactionAlerts alerts;
    private final TransactionRunner transactions;

    public ResponseEntity<?> create(Member member, AccountType type) {
        AccountCreateRequestDto request = new AccountCreateRequestDto();
        request.setAccountType(type);

        return create(member, request);
    }

    public ResponseEntity<?> create(Member member, AccountCreateRequestDto input) {
        AccountCreateRequestDto request = input == null ? new AccountCreateRequestDto() : input;

        return write(() -> {
            AccountType type = request.getAccountType() == null ? AccountType.DEPOSIT_WITHDRAWAL : request.getAccountType();
            Account source = switch (type) {
                case INSTALLMENT_SAVINGS -> accountService.lockSavingsSource(member, request);
                case TIME_DEPOSIT -> accountService.lockDepositSource(member, request);
                case DEPOSIT_WITHDRAWAL -> null;
            };
            Account account = accountService.createAccount(member, request, source);

            if (type.isInterestBearing()) {
                long amount = type == AccountType.INSTALLMENT_SAVINGS ? request.getMonthlySavingsAmount() : request.getTimeDepositAmount();
                alerts.send(accountTransactions.recordOpening(source, account, amount));
            }

            return ApiResponses.ok(Map.of(
                    "accountNum", account.getAccount(),
                    "accountType", account.getAccountType()
            ));
        });
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> getList(Member member) {
        return ApiResponses.ok(Map.of(
                "list", accountService.findByMember(member),
                "name", member.getName(),
                "result", 10L
        ));
    }

    public ResponseEntity<?> tranAccount(AccountTranDto dto, Member member) {
        return moveFunds(dto, member, AccountTransactionType.TRANSFER);
    }

    public ResponseEntity<?> deposit(AccountTranDto dto, Member member) {
        return moveFunds(dto, member, AccountTransactionType.DEPOSIT);
    }

    private ResponseEntity<?> moveFunds(AccountTranDto dto, Member member, AccountTransactionType type) {
        return write(() -> {
            validateAmount(dto);
            boolean transfer = type == AccountTransactionType.TRANSFER;
            LockedAccounts accounts = transfer
                    ? accountService.lockPair(dto.getAccount(), dto.getTranAccount())
                    : new LockedAccounts(null, lock(dto.getAccount()));
            requireOwner(transfer ? accounts.source() : accounts.target(), member);

            // Check the request key after acquiring the same account locks as the original operation.
            String key = dto.getOperationKey() == null ? null : member.getId() + ":" + dto.getOperationKey();
            AccountTransaction previous = key == null ? null : accountTransactions.previous(key);
            if (previous != null) {
                requireSameMovement(previous, type, accounts, dto.getAmount());
                return movementResult(previous);
            }

            LocalDateTime time = LocalDateTime.now();
            AccountTransaction entry;
            if (transfer) {
                accountService.tranAccount(accounts.source(), accounts.target(), dto.getAmount(), time, key);
                entry = accountTransactions.recordTransfer(accounts.source(), accounts.target(), dto.getAmount(), time);
            } else {
                accountService.deposit(accounts.target(), dto.getAmount(), time);
                entry = accountTransactions.recordDeposit(accounts.target(), dto.getAmount(), time);
            }
            entry.setOperationKey(key);
            alerts.send(entry);
            return movementResult(entry);
        });
    }

    private void requireSameMovement(AccountTransaction previous, AccountTransactionType type,
                                     LockedAccounts accounts, long amount) {
        if (previous.getTransactionType() != type || previous.getAmount() != amount
                || !previous.getDepositAccount().getAccount().equals(accounts.target().getAccount())
                || (type == AccountTransactionType.TRANSFER
                    && !previous.getWithdrawalAccount().getAccount().equals(accounts.source().getAccount()))) {
            throw new BusinessStateException("이미 다른 거래에 사용된 요청 번호입니다");
        }
    }

    private ResponseEntity<?> movementResult(AccountTransaction entry) {
        if (entry.getTransactionType() == AccountTransactionType.TRANSFER)
            return ApiResponses.ok(Map.of("message", "정상적으로 이체되었습니다"));
        return ApiResponses.ok(Map.of("amount", entry.getBalanceAfterTransaction(),
                "message", "정상적으로 입금되었습니다"));
    }

    public ResponseEntity<?> changeAccountName(AccountRequestDto dto, Member member) {
        return write(() -> {
            Account account = lock(dto.getAccount());

            requireOwner(account, member);
            accountService.changeAccountName(account, dto.getName());

            return ApiResponses.ok();
        });
    }

    public ResponseEntity<?> delete(String number, Member member) {
        return write(() -> {
            Account account = lock(number);

            requireOwner(account, member);

            if (account.getAccountType() == AccountType.DEPOSIT_WITHDRAWAL && accountService.fundsActiveSavings(account))
                throw new IllegalArgumentException("적금 자동이체에 사용 중인 입출금 계좌는 삭제할 수 없습니다");

            if (account.isInterestBearing() && account.getAccountStatus() != AccountStatus.TERMINATED)
                throw new IllegalArgumentException("예적금 계좌는 해지 정산 기능을 이용해주세요");

            accountService.deleteLockedAccount(account);

            return ApiResponses.ok();
        });
    }

    public ResponseEntity<?> terminate(String number, String settlementNumber, Member member) {
        return write(() -> {
            requireSettlementNumber(settlementNumber);

            LockedAccounts accounts = accountService.lockPair(number, settlementNumber);
            LocalDateTime time = LocalDateTime.now();
            AccountSettlementResult settlement = accountService.closeInterestAccount(accounts.source(), accounts.target(), member, time);

            accountTransactions.recordSettlement(accounts.source(), accounts.target(), settlement, time).forEach(alerts::send);

            return ApiResponses.ok(Map.of(
                    "settlement", settlement,
                    "message", settlement.matured() ? "만기 해지가 완료되었습니다" : "중도 해지가 완료되었습니다"
            ));
        });
    }

    public ResponseEntity<?> previewTermination(String number, String settlementNumber, Member member) {
        return accountResult(() -> {
            requireSettlementNumber(settlementNumber);
            LocalDateTime time = LocalDateTime.now();
            AccountSettlementResult preview = accountService.previewTermination(number, settlementNumber, member, time);
            return ApiResponses.ok(Map.of("settlement", preview, "calculatedAt", time));
        });
    }

    private void requireSettlementNumber(String settlementNumber) {
        if (settlementNumber == null || settlementNumber.isBlank())
            throw new IllegalArgumentException("정산받을 입출금 계좌를 선택해주세요");
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> getListByAccount(String accountNumber, int page, Member member) {
        Long ownerId = accountService.findAccountOwnerId(accountNumber).orElse(null);
        if (ownerId == null) return accountNotFound();
        if (member == null || !ownerId.equals(member.getId())) {
            return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of(
                    "message", "본인 계좌만 조회할 수 있습니다"
            ));
        }

        Page<AccountTransactionResponseDto> transactionPage = accountTransactions.history(accountNumber, ownerId, page);

        return ApiResponses.ok(Map.of(
                "list", transactionPage.getContent(),
                "page", transactionPage.getNumber(),
                "size", transactionPage.getSize(),
                "totalPages", transactionPage.getTotalPages(),
                "totalElements", transactionPage.getTotalElements(),
                "hasNext", transactionPage.hasNext(),
                "hasPrevious", transactionPage.hasPrevious()
        ));
    }

    public ResponseEntity<?> cancel(Long transactionId, Member member) {
        return write(() -> {
            AccountTransaction original = accountTransactions.findUpdate(transactionId);
            CancellationEligibility.evaluate(original, member, LocalDateTime.now()).requireAllowed();

            LockedAccounts reversal = accountService.lockForReversal(original);
            LocalDateTime time = LocalDateTime.now();
            accountService.reverseBalances(reversal, original.getAmount(), time);
            original.cancel();

            AccountTransactionCancellation canceled = accountTransactions.cancelTransaction(
                    original, reversal.source(), reversal.target(), time);
            alerts.send(canceled.original());
            return ApiResponses.ok(Map.of(
                    "transaction", new AccountTransactionResponseDto(canceled.cancellation(), member),
                    "message", "거래가 취소되었습니다"
            ));
        });
    }

    private Account lock(String number) {
        if (number == null || number.isBlank()) throw new IllegalArgumentException("존재하지 않는 계좌입니다");

        return accountService.findByAccountForUpdate(number);
    }

    private ResponseEntity<?> accountNotFound() {
        return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of(
                "message", "존재하지 않는 계좌입니다"
        )));
    }

    private void requireOwner(Account account, Member member) {
        if (!account.isOwnedBy(member))
            throw new SecurityException("본인 계좌만 사용할 수 있습니다");
    }

    private void validateAmount(AccountTranDto dto) {
        if (dto == null || dto.getAmount() < 10_000L)
            throw new IllegalArgumentException("거래 금액은 1만원 이상이어야 합니다");
    }

    private ResponseEntity<?> write(Supplier<ResponseEntity<?>> action) {
        return accountResult(() -> transactions.write(action));
    }

    private ResponseEntity<?> accountResult(Supplier<ResponseEntity<?>> action) {
        try {
            return action.get();
        } catch (SecurityException error) {
            return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of("message", error.getMessage()));
        } catch (IllegalArgumentException | ArithmeticException error) {
            return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of("message", error.getMessage())));
        }
    }
}
