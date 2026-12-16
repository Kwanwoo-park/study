package spring.study.account.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.dto.*;
import spring.study.account.dto.AccountTransactionCancellation;
import spring.study.account.entity.*;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.common.component.TransactionRunner;
import spring.study.common.component.BusinessResponse;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class AccountFacade {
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

            return ResponseEntity.ok(Map.of(
                    "result", 10L,
                    "accountNum", account.getAccount(),
                    "accountType", account.getAccountType()
            ));
        });
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> getList(Member member) {
        return ResponseEntity.ok(Map.of(
                "list", accountService.findByMember(member),
                "name", member.getName(),
                "result", 10L
        ));
    }

    public ResponseEntity<?> tranAccount(AccountTranDto dto, Member member) {
        return moveFunds(dto, member, true);
    }

    public ResponseEntity<?> deposit(AccountTranDto dto, Member member) {
        return moveFunds(dto, member, false);
    }

    private ResponseEntity<?> moveFunds(AccountTranDto dto, Member member, boolean transfer) {
        return write(() -> {
            validateAmount(dto);
            Account[] accounts = transfer ? lockPair(dto.getAccount(), dto.getTranAccount())
                    : new Account[]{lock(dto.getAccount()), null};
            Account source = accounts[0], target = accounts[1];
            requireOwner(source, member);
            // A retry locks the same source first. The unique key also protects cross-account races.
            String key = dto.getOperationKey() == null ? null : member.getId() + ":" + dto.getOperationKey();
            AccountTransaction previous = key == null ? null : accountTransactions.previous(key);
            if (previous != null) {
                if (previous.getAmount() != dto.getAmount()
                        || previous.getTransactionType() != (transfer ? AccountTransactionType.TRANSFER : AccountTransactionType.DEPOSIT)
                        || !previous.getDepositAccount().getAccount().equals(transfer ? target.getAccount() : source.getAccount())
                        || (transfer && !previous.getWithdrawalAccount().getAccount().equals(source.getAccount()))) {
                    throw new spring.study.common.exception.BusinessStateException("이미 다른 거래에 사용된 요청 번호입니다");
                }
                return movementResult(previous, transfer);
            }
            LocalDateTime time = LocalDateTime.now();
            AccountTransaction entry;
            if (transfer) {
                accountService.tranAccount(source, target, dto.getAmount(), time);
                entry = accountTransactions.recordTransfer(source, target, dto.getAmount(), time);
            } else {
                accountService.deposit(source, dto.getAmount(), time);
                entry = accountTransactions.recordDeposit(source, dto.getAmount(), time);
            }
            entry.setOperationKey(key);
            alerts.send(entry);
            return movementResult(entry, transfer);
        });
    }

    private ResponseEntity<?> movementResult(AccountTransaction entry, boolean transfer) {
        if (transfer) return ResponseEntity.ok(Map.of("result", 10L, "message", "정상적으로 이체되었습니다"));
        return ResponseEntity.ok(Map.of("result", 10L, "amount", entry.getBalanceAfterTransaction(),
                "message", "정상적으로 입금되었습니다"));
    }

    public ResponseEntity<?> changeAccountName(AccountRequestDto dto, Member member) {
        return write(() -> {
            Account account = lock(dto.getAccount());

            requireOwner(account, member);
            accountService.changeAccountName(account.getAccount(), dto.getName());

            return ResponseEntity.ok(Map.of(
                    "result", 10L
            ));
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

            accountService.deleteByAccount(number);

            return ResponseEntity.ok(Map.of(
                    "result", 10L
            ));
        });
    }

    public ResponseEntity<?> terminate(String number, String settlementNumber, Member member) {
        return write(() -> {
            if (settlementNumber == null || settlementNumber.isBlank())
                throw new IllegalArgumentException("정산받을 입출금 계좌를 선택해주세요");

            Account[] accounts = lockPair(number, settlementNumber);
            LocalDateTime time = LocalDateTime.now();
            AccountSettlementResult settlement = accountService.closeInterestAccount(accounts[0], accounts[1], member, time);

            accountTransactions.recordSettlement(accounts[0], accounts[1], settlement, time).forEach(alerts::send);

            return ResponseEntity.ok(Map.of(
                    "result", 10L,
                    "settlement", settlement,
                    "message", settlement.matured() ? "만기 해지가 완료되었습니다" : "중도 해지가 완료되었습니다"
            ));
        });
    }

    public ResponseEntity<?> previewTermination(String number, String settlementNumber, Member member) {
        try {
            if (settlementNumber == null || settlementNumber.isBlank())
                throw new IllegalArgumentException("정산받을 입출금 계좌를 선택해주세요");
            LocalDateTime time = LocalDateTime.now();
            AccountSettlementResult preview = accountService.previewTermination(number, settlementNumber, member, time);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(Map.of("result", 10L, "settlement", preview, "calculatedAt", time));
        } catch (SecurityException error) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("result", -10L, "message", error.getMessage()));
        } catch (IllegalArgumentException | ArithmeticException error) {
            return BusinessResponse.INVALID_INPUT.expected(ResponseEntity.badRequest().body(Map.of("result", -10L, "message", error.getMessage())));
        }
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> getListByAccount(String accountNumber, int page, Member member) {
        if (accountNumber == null || accountNumber.isBlank() || !accountService.existsByAccount(accountNumber))
            return accountNotFound();

        Account account = accountService.findByAccount(accountNumber);

        if (account.getAccountStatus() == AccountStatus.DELETED) return accountNotFound();
        if (member == null || account.getMember() == null || !account.getMember().getId().equals(member.getId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "result", -10L,
                    "message", "본인 계좌만 조회할 수 있습니다"
            ));
        }

        Page<AccountTransaction> transactionPage = accountTransactions.findByAccount(account, page);

        return ResponseEntity.ok(Map.of(
                "result", 10L,
                "list", transactionPage.getContent().stream()
                        .map(transaction -> new AccountTransactionResponseDto(transaction, member))
                        .toList(),
                "page", transactionPage.getNumber(),
                "size", transactionPage.getSize(),
                "totalPages", transactionPage.getTotalPages(),
                "totalElements", transactionPage.getTotalElements(),
                "hasNext", transactionPage.hasNext(),
                "hasPrevious", transactionPage.hasPrevious()
        ));
    }

    public ResponseEntity<?> cancel(Long transactionId, Member member) {
        try {
            AccountTransactionResponseDto cancelTransaction = transactions.write(() -> {
                AccountTransaction transaction = accountTransactions.findUpdate(transactionId);

                validateCancelable(transaction, member);

                Account originalTarget = transaction.getDepositAccount();
                Account originalSource = transaction.getWithdrawalAccount();
                Account[] lockedAccounts = lockAccounts(originalTarget, originalSource);
                Account reversalSource = accountByNumber(lockedAccounts, originalTarget);
                Account reversalTarget = accountByNumber(lockedAccounts, originalSource);
                LocalDateTime cancellationTime = LocalDateTime.now();

                if (reversalSource != null) {
                    accountService.validateWithdrawal(reversalSource);
                    accountService.accrueInterest(reversalSource, cancellationTime);

                    if (reversalSource.getAmount() < transaction.getAmount()) {
                        throw new IllegalArgumentException("취소할 계좌의 잔액이 부족합니다");
                    }

                    reversalSource.subAmount(transaction.getAmount());
                }

                if (reversalTarget != null) {
                    accountService.accrueInterest(reversalTarget, cancellationTime);
                    reversalTarget.addAmount(transaction.getAmount());
                }

                transaction.cancel();

                AccountTransactionCancellation canceled = accountTransactions.cancelTransaction(transaction, reversalSource, reversalTarget, cancellationTime);
                alerts.send(canceled.original());
                return new AccountTransactionResponseDto(canceled.cancellation());
            });

            return ResponseEntity.ok(Map.of(
                    "result", 10L,
                    "transaction", cancelTransaction,
                    "message", "거래가 취소되었습니다"
            ));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "result", -10L,
                    "message", e.getMessage()
            ));
        } catch (IllegalArgumentException e) {
            return BusinessResponse.INVALID_INPUT.expected(ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "result", -10L,
                    "message", e.getMessage()
            )));
        }
    }

    private Account lock(String number) {
        if (number == null || number.isBlank()) throw new IllegalArgumentException("존재하지 않는 계좌입니다");

        return accountService.findByAccountForUpdate(number);
    }

    private Account[] lockPair(String source, String target) {
        if (source == null || source.isBlank() || target == null || target.isBlank())
            throw new IllegalArgumentException("존재하지 않는 계좌입니다");

        if (source.equals(target)) throw new IllegalArgumentException("같은 계좌로 이체할 수 없습니다");

        if (source.compareTo(target) < 0) return new Account[]{lock(source), lock(target)};

        Account targetAccount = lock(target);
        return new Account[]{lock(source), targetAccount};
    }

    private ResponseEntity<?> accountNotFound() {
        return BusinessResponse.INVALID_INPUT.expected(ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "result", -10L,
                "message", "존재하지 않는 계좌입니다"
        )));
    }

    private void requireOwner(Account account, Member member) {
        if (member == null || account.getMember() == null || !account.getMember().getId().equals(member.getId()))
            throw new SecurityException("본인 계좌만 사용할 수 있습니다");
    }

    private void validateAmount(AccountTranDto dto) {
        if (dto == null || dto.getAmount() < 10_000L)
            throw new IllegalArgumentException("거래 금액은 1만원 이상이어야 합니다");
    }

    private ResponseEntity<?> write(Supplier<ResponseEntity<?>> action) {
        try {
            return transactions.write(action);
        } catch (SecurityException error) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("result", -10L, "message", error.getMessage()));
        } catch (IllegalArgumentException | ArithmeticException error) {
            return BusinessResponse.INVALID_INPUT.expected(ResponseEntity.badRequest().body(Map.of("result", -10L, "message", error.getMessage())));
        }
    }

    private void validateCancelable(AccountTransaction transaction, Member member) {
        AccountTransactionType type = transaction.getTransactionType();
        if (!isTransactionOwner(transaction, member)) {
            String message = type == AccountTransactionType.TRANSFER
                    ? "계좌이체는 보낸 사람만 취소할 수 있습니다" : "본인 거래만 취소할 수 있습니다";
            throw new SecurityException(message);
        }
        if (type == AccountTransactionType.CANCEL) {
            throw new IllegalArgumentException("취소 거래는 다시 취소할 수 없습니다");
        }
        if (type == AccountTransactionType.INTEREST || type == AccountTransactionType.TERMINATION
                || type == AccountTransactionType.SAVINGS_PAYMENT || type == AccountTransactionType.TIME_DEPOSIT_OPENING) {
            throw new IllegalArgumentException("이자, 해지 정산 및 예적금 개설 거래는 취소할 수 없습니다");
        }
        if (transaction.getTransactionStatus() != AccountTransactionStatus.COMPLETED) {
            throw new IllegalArgumentException("완료된 거래만 취소할 수 있습니다");
        } else if (transaction.getTransactionTime().plusDays(1).isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("거래 후 하루가 지난 거래는 취소할 수 없습니다");
        }
    }

    private boolean isTransactionOwner(AccountTransaction transaction, Member member) {
        Long memberId = member.getId();
        Account withdrawalAccount = transaction.getWithdrawalAccount();
        Account depositAccount = transaction.getDepositAccount();

        return switch (transaction.getTransactionType()) {
            case DEPOSIT, REFUND -> isAccountOwner(depositAccount, memberId);
            default -> isAccountOwner(withdrawalAccount, memberId);
        };
    }

    private Account accountByNumber(Account[] accounts, Account original) {
        if (original == null) return null;

        for (Account account : accounts) {
            if (account.getAccount().equals(original.getAccount())) return account;
        }

        throw new IllegalStateException("거래 계좌 잠금에 실패했습니다");
    }

    private Account[] lockAccounts(Account first, Account second) {
        if (first == null && second == null) return new Account[0];
        else if (first == null) return new Account[]{accountService.findByAccountForUpdate(second.getAccount())};
        else if (second == null) return new Account[]{accountService.findByAccountForUpdate(first.getAccount())};

        if (first.getAccount().compareTo(second.getAccount()) > 0)
            return new Account[]{lock(second.getAccount()), lock(first.getAccount())};

        return new Account[]{lock(first.getAccount()), lock(second.getAccount())};
    }

    private boolean isAccountOwner(Account account, Long memberId) {
        return account != null && account.getMember() != null && account.getMember().getId().equals(memberId);
    }
}
