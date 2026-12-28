package spring.study.account.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.account.dto.AccountCreateRequestDto;
import spring.study.account.dto.AccountNumberProjection;
import spring.study.account.dto.AccountOption;
import spring.study.account.dto.AccountResponseDto;
import spring.study.account.dto.AccountSettlementResult;
import spring.study.account.dto.TransferRecipient;
import spring.study.account.entity.Account;
import spring.study.account.entity.AccountStatus;
import spring.study.account.entity.AccountTransaction;
import spring.study.account.entity.AccountType;
import spring.study.account.repository.AccountRepository;
import spring.study.common.exception.BusinessStateException;
import spring.study.member.entity.Member;
import spring.study.payment.PaymentApproval;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class AccountService {
    private static final List<AccountType> RECIPIENT_TYPES =
            List.of(AccountType.DEPOSIT_WITHDRAWAL, AccountType.INSTALLMENT_SAVINGS);

    private final AccountRepository accountRepository;
    private final PaymentApproval approval;

    @Transactional
    public Account createAccount(Member member, AccountCreateRequestDto requestDto, Account source) {
        AccountCreateRequestDto request = requestDto == null ? new AccountCreateRequestDto() : requestDto;
        AccountType type = request.getAccountType() == null ? AccountType.DEPOSIT_WITHDRAWAL : request.getAccountType();

        validateNewAccount(member, request, source, type);

        Account account = Account.builder()
                .account(nextAccountNumber())
                .amount(0L)
                .name(type.getDefaultAccountName())
                .accountType(type)
                .member(member)
                .build();

        if (type == AccountType.INSTALLMENT_SAVINGS) {
            account.configureAutoSavings(source, request.getMonthlySavingsAmount(), request.getMonthlySavingsDay(), LocalDate.now());
        } else if (type == AccountType.TIME_DEPOSIT) {
            account.setDepositTerm(request.getMaturityMonths());
        }

        Account savedAccount = accountRepository.save(account);
        if (type == AccountType.INSTALLMENT_SAVINGS) {
            openSavingsAccount(source, savedAccount, request.getMonthlySavingsAmount());
        } else if (type == AccountType.TIME_DEPOSIT) {
            openTimeDeposit(source, savedAccount, request.getTimeDepositAmount());
        }
        return savedAccount;
    }

    private void validateNewAccount(Member member, AccountCreateRequestDto request, Account source, AccountType type) {
        if (!type.isInterestBearing()) return;
        boolean hasCheckingAccount = accountRepository.existsByMemberAndAccountTypeAndAccountStatus(
                member, AccountType.DEPOSIT_WITHDRAWAL, AccountStatus.ACTIVE);
        if (!hasCheckingAccount) {
            throw new IllegalArgumentException("예적금 계좌를 만들려면 먼저 활성 상태의 입출금 계좌가 필요합니다");
        }

        if (type == AccountType.INSTALLMENT_SAVINGS) {
            validateSavingsRequest(request);
            validateOpeningSource(source, member, request.getMonthlySavingsAmount(), "적금 납입");
        } else if (type == AccountType.TIME_DEPOSIT) {
            validateTimeDeposit(request);
            validateOpeningSource(source, member, request.getTimeDepositAmount(), "예금");
        }
    }

    private String nextAccountNumber() {
        String accountNumber;
        do {
            accountNumber = "919" + createAccountLast();
        } while (accountRepository.existsById(accountNumber));
        return accountNumber;
    }

    @Transactional(readOnly = true)
    public List<String> findDueSavingsNumbers(LocalDate processingDate) {
        return accountRepository.findByAccountTypeAndAccountStatusInAndSavingsAutoTransfer_NextPaymentDateLessThanEqual(
                        AccountType.INSTALLMENT_SAVINGS, List.of(AccountStatus.ACTIVE, AccountStatus.MATURED), processingDate)
                .stream().map(AccountNumberProjection::account).toList();
    }

    @Transactional(readOnly = true)
    public Optional<Long> findAccountOwnerId(String number) {
        if (number == null || number.isBlank()) return Optional.empty();
        return accountRepository.findOwnerId(number, AccountStatus.DELETED);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Account findByAccountForUpdate(String accountNum) {
        return accountRepository.findByAccount(accountNum)
                .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 계좌입니다"));
    }

    /** Always in money movement order, independent of the database lock order. */
    public record LockedAccounts(Account source, Account target) {}

    /** Transfers, payments, settlements and reversals acquire both row locks in account number order. */
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedAccounts lockPair(String source, String target) {
        if (source == null || source.isBlank() || target == null || target.isBlank())
            throw new IllegalArgumentException("존재하지 않는 계좌입니다");
        if (source.equals(target)) throw new IllegalArgumentException("같은 계좌로 이체할 수 없습니다");
        if (source.compareTo(target) < 0) {
            return new LockedAccounts(findByAccountForUpdate(source), findByAccountForUpdate(target));
        }
        Account recipient = findByAccountForUpdate(target);
        return new LockedAccounts(findByAccountForUpdate(source), recipient);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public LockedAccounts lockForReversal(AccountTransaction original) {
        Account source = original.getDepositAccount();
        Account target = original.getWithdrawalAccount();
        if (source == null && target == null) throw new IllegalStateException("거래 계좌 잠금에 실패했습니다");
        // A deposit or withdrawal has only one leg.
        if (source == null) return new LockedAccounts(null, findByAccountForUpdate(target.getAccount()));
        if (target == null) return new LockedAccounts(findByAccountForUpdate(source.getAccount()), null);
        return lockPair(source.getAccount(), target.getAccount());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requirePayoutAccount(Member seller, String number) {
        if (number == null || !number.matches("[0-9]{1,32}") ||
                accountRepository.findByAccount(number).filter(account -> isOwnActiveChecking(account, seller)).isEmpty())
            throw new BusinessStateException("정산받을 본인 입출금 계좌를 선택해 주세요.");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void pay(Account source, Member buyer, Account target, Member seller, long price,
                    String description, String reference) {
        if (price <= 0 || buyer.getId().equals(seller.getId())) throw new IllegalArgumentException("결제할 수 없는 거래입니다.");
        if (!isOwnActiveChecking(source, buyer)) throw new IllegalArgumentException("본인의 활성 입출금 계좌로만 결제할 수 있습니다.");
        if (!isOwnActiveChecking(target, seller)) throw new BusinessStateException("받는 분의 입출금 계좌를 사용할 수 없습니다.");
        if (source.getAmount() < price) throw new BusinessStateException("결제 계좌의 잔액이 부족합니다.");
        if (target.getAmount() > Long.MAX_VALUE - price) throw new BusinessStateException("정산 계좌의 잔액 한도를 초과합니다.");
        approval.payment(buyer, source.getAccount(), seller, target.getAccount(), price, description, reference);
        source.subAmount(price);
        target.addAmount(price);
    }

    @Transactional(readOnly = true)
    public List<AccountResponseDto> findByMember(Member member) {
        return accountRepository.findByMemberAndAccountStatusNot(member, AccountStatus.DELETED)
                .stream().map(AccountResponseDto::new).toList();
    }

    @Transactional(readOnly = true)
    public boolean hasTransferRecipient(Member member) {
        return accountRepository.existsByMemberAndAccountStatusAndAccountTypeIn(member, AccountStatus.ACTIVE, RECIPIENT_TYPES);
    }

    @Transactional(readOnly = true)
    public List<TransferRecipient> transferRecipients(Member member) {
        return accountRepository.findRecipients(member, AccountStatus.ACTIVE, RECIPIENT_TYPES);
    }

    @Transactional(readOnly = true)
    public List<AccountOption> paymentOptions(Member member) {
        return accountRepository.findOptionsByMemberAndAccountTypeAndAccountStatus(
                member, AccountType.DEPOSIT_WITHDRAWAL, AccountStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public List<Account> findAll() {
        return accountRepository.findAll();
    }

    @Transactional(readOnly = true)
    public boolean fundsActiveSavings(Account sourceAccount) {
        if (sourceAccount == null) return false;

        return accountRepository.existsBySavingsAutoTransfer_SourceAccountAndAccountStatusIn(sourceAccount, List.of(AccountStatus.ACTIVE, AccountStatus.MATURED));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void changeAccountName(Account account, String name) {
        if (name == null || name.isBlank())
            throw new IllegalArgumentException("계좌명을 입력해주세요");
        else if (name.trim().length() > 100)
            throw new IllegalArgumentException("계좌명은 100자 이하여야 합니다");

        account.changeName(name.trim());
    }

    @Transactional
    public void tranAccount(Account account, Account tranAccount, Long amount, LocalDateTime transactionTime,
                            String operationKey) {
        validateAmount(amount);
        validateWithdrawal(account);
        validateDeposit(tranAccount);

        prepareBalanceChange(account, transactionTime);
        prepareBalanceChange(tranAccount, transactionTime);

        if (account.getAmount() - amount < 0)
            throw new IllegalArgumentException("이체 금액이 계좌 잔액보다 큽니다");
        if (tranAccount.getMember() == null) throw new IllegalArgumentException("받는 계좌를 확인해 주세요.");
        if (tranAccount.getAmount() > Long.MAX_VALUE - amount)
            throw new IllegalArgumentException("받는 계좌의 잔액 한도를 초과합니다.");
        approval.payment(account.getMember(), account.getAccount(), tranAccount.getMember(), tranAccount.getAccount(),
                amount, "계좌 이체", operationKey);

        account.subAmount(amount);
        tranAccount.addAmount(amount);
    }

    @Transactional
    public void deposit(Account account, Long amount, LocalDateTime transactionTime) {
        validateAmount(amount);
        validateDeposit(account);
        prepareBalanceChange(account, transactionTime);
        account.addAmount(amount);
    }

    @Transactional
    public AccountSettlementResult closeInterestAccount(Account source, Account settlementAccount, Member member,
                                                            LocalDateTime time) {
        validateSettlement(source, settlementAccount, member);
        boolean matured = source.getMaturityAt() != null && !time.isBefore(source.getMaturityAt());
        long principal = source.getAmount();
        long interest = source.terminateAndGetInterest(time);
        long settlementAmount = Math.addExact(principal, interest);

        source.clearAmount();
        settlementAccount.addAmount(settlementAmount);

        return new AccountSettlementResult(source.getAccount(), settlementAccount.getAccount(), principal, interest, settlementAmount, matured);
    }

    @Transactional(readOnly = true)
    public AccountSettlementResult previewTermination(String number, String settlementNumber, Member member, LocalDateTime time) {
        Account source = accountRepository.findById(number).orElseThrow(() -> new IllegalArgumentException("존재하지 않는 계좌입니다"));
        Account settlement = accountRepository.findById(settlementNumber).orElseThrow(() -> new IllegalArgumentException("존재하지 않는 계좌입니다"));
        validateSettlement(source, settlement, member);
        long principal = source.getAmount();
        long interest = source.estimatePayableInterest(time);
        long total = Math.addExact(principal, interest);
        Math.addExact(settlement.getAmount(), total);
        boolean matured = source.getMaturityAt() != null && !time.isBefore(source.getMaturityAt());
        return new AccountSettlementResult(number, settlementNumber, principal, interest, total, matured);
    }

    @Transactional(readOnly = true)
    public List<String> dueForMaturity(LocalDateTime now, String after, int size) {
        return accountRepository.dueForMaturity(AccountStatus.ACTIVE, now, after, org.springframework.data.domain.PageRequest.of(0, size));
    }

    @Transactional
    public void markMatured(String number, LocalDateTime now) {
        Account account = findByAccountForUpdate(number);
        if (account.getAccountStatus() != AccountStatus.ACTIVE || account.getMaturityAt() == null || account.getMaturityAt().isAfter(now)) return;
        account.accrueInterestUntil(now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void reverseBalances(LockedAccounts reversal, long amount, LocalDateTime time) {
        Account source = reversal.source();
        Account target = reversal.target();
        if (source != null) {
            validateWithdrawal(source);
            prepareBalanceChange(source, time);
            if (source.getAmount() < amount) throw new IllegalArgumentException("취소할 계좌의 잔액이 부족합니다");
            source.subAmount(amount);
        }
        if (target != null) {
            prepareBalanceChange(target, time);
            target.addAmount(amount);
        }
    }

    private void validateWithdrawal(Account account) {
        if (account.getAccountType() == AccountType.INSTALLMENT_SAVINGS) {
            throw new IllegalArgumentException("적금 계좌에서는 출금 또는 이체할 수 없습니다");
        }
        if (account.getAccountType() == AccountType.TIME_DEPOSIT) {
            throw new IllegalArgumentException("예금 계좌에서는 입금, 출금 또는 이체할 수 없습니다");
        }
    }

    @Transactional
    public void deleteByAccount(String accountNum) {
        deleteLockedAccount(findByAccountForUpdate(accountNum));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteLockedAccount(Account account) {
        validateClosable(account);
        if (account.getMember() != null && account.getAccount().equals(account.getMember().getSupportAccount()))
            account.getMember().receiveSupportIn(null);
        account.setAccountStatus(AccountStatus.DELETED);
    }

    @Transactional
    public void deleteByMember(Member member) {
        List<Account> accounts = accountRepository.findByMemberOrderByAccount(member);
        accounts.forEach(this::validateClosable);
        // Keep the accounts referenced by transaction history, without the withdrawn member.
        accounts.forEach(account -> {
            account.setAccountStatus(AccountStatus.DELETED);
            account.setMember(null);
        });
    }

    private void validateClosable(Account account) {
        if (account.getAmount() != 0L) {
            throw new BusinessStateException("계좌 잔액을 모두 정리한 후 삭제 또는 탈퇴해 주세요");
        }
        if (account.isInterestBearing() && account.getAccountStatus() != AccountStatus.TERMINATED
                && account.getAccountStatus() != AccountStatus.DELETED) {
            throw new BusinessStateException("예·적금 계좌를 해지한 후 탈퇴해 주세요");
        }
    }

    private String createAccountLast() {
        long timestamp = Instant.now().toEpochMilli();
        int digitLength = ThreadLocalRandom.current().nextInt(10, 14);
        long min = (long) Math.pow(10, digitLength - 1);
        long max = (long) Math.pow(10, digitLength);
        long range = max - min;
        long randomValue = ThreadLocalRandom.current().nextLong(range);

        return String.valueOf(min + Math.floorMod(timestamp + randomValue, range));
    }

    private void validateActive(Account account) {
        if (account.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new IllegalArgumentException("만기 또는 해지된 계좌는 거래할 수 없습니다");
        }
    }

    private void validateDeposit(Account account) {
        if (account.getAccountType() == AccountType.TIME_DEPOSIT) {
            throw new IllegalArgumentException("예금 계좌에서는 입금, 출금 또는 이체할 수 없습니다");
        }
    }

    private void prepareBalanceChange(Account account, LocalDateTime calculationTime) {
        account.accrueInterestUntil(calculationTime);
        validateActive(account);
    }

    private void validateSettlement(Account source, Account settlementAccount, Member member) {
        if (!source.isOwnedBy(member) || !settlementAccount.isOwnedBy(member)) {
            throw new SecurityException("본인 계좌로만 해지 정산할 수 있습니다");
        } else if (!source.isInterestBearing()) {
            throw new IllegalArgumentException("예적금 계좌만 해지할 수 있습니다");
        } else if (source.getAccountStatus() == AccountStatus.TERMINATED || source.getAccountStatus() == AccountStatus.DELETED) {
            throw new IllegalArgumentException("이미 해지된 계좌입니다");
        } else if (settlementAccount.getAccountType() != AccountType.DEPOSIT_WITHDRAWAL
                || settlementAccount.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new IllegalArgumentException("활성 상태의 입출금 계좌로만 정산할 수 있습니다");
        } else if (source.getAccount().equals(settlementAccount.getAccount())) {
            throw new IllegalArgumentException("해지할 계좌와 정산 계좌는 다르게 선택해주세요");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Account lockSavingsSource(Member member, AccountCreateRequestDto requestDto) {
        validateSavingsRequest(requestDto);
        Account source = selectAndLockSource(member, requestDto.getSavingsSourceAccount(),
                "적금 자동이체에 사용할 입출금 계좌를 선택해주세요",
                "본인의 활성 입출금 계좌만 자동이체 계좌로 선택할 수 있습니다");
        if (source.getAmount() < requestDto.getMonthlySavingsAmount()) {
            throw new IllegalArgumentException("선택한 입출금 계좌의 잔액이 적금 납입 금액보다 부족합니다");
        }
        return source;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Account lockDepositSource(Member member, AccountCreateRequestDto requestDto) {
        validateTimeDeposit(requestDto);
        Account source = selectAndLockSource(member, requestDto.getTimeDepositSourceAccount(),
                "예금 원금을 출금할 입출금 계좌를 선택해주세요",
                "본인의 활성 입출금 계좌만 예금 출금 계좌로 선택할 수 있습니다");
        if (source.getAmount() < requestDto.getTimeDepositAmount()) {
            throw new IllegalArgumentException("선택한 입출금 계좌의 잔액이 예금 금액보다 부족합니다");
        }
        return source;
    }

    private Account selectAndLockSource(Member member, String requestedSource, String selectionRequired, String invalidAccount) {
        String selected = requestedSource;
        if (selected == null || selected.isBlank()) {
            // Two numbers suffice to distinguish a single choice from multiple candidates.
            List<AccountNumberProjection> candidates = accountRepository.findFirst2ByMemberAndAccountTypeAndAccountStatus(
                    member, AccountType.DEPOSIT_WITHDRAWAL, AccountStatus.ACTIVE);
            if (candidates.size() != 1) throw new IllegalArgumentException(selectionRequired);
            selected = candidates.get(0).account();
        }

        Account lockedSource = accountRepository.findByAccountAndMemberAndAccountTypeAndAccountStatus(
                        selected, member, AccountType.DEPOSIT_WITHDRAWAL, AccountStatus.ACTIVE)
                .orElseThrow(() -> new IllegalArgumentException(invalidAccount));
        if (!isOwnActiveChecking(lockedSource, member)) throw new IllegalArgumentException(invalidAccount);
        return lockedSource;
    }

    private void openTimeDeposit(Account source, Account timeDeposit, long amount) {
        source.subAmount(amount);
        timeDeposit.addAmount(amount);
    }

    private void openSavingsAccount(Account source, Account savings, long amount) {
        source.subAmount(amount);
        savings.addAmount(amount);

        savings.completeFirstPayment(LocalDateTime.now().toLocalDate());
    }
    private void validateSavingsRequest(AccountCreateRequestDto requestDto) {
        if (requestDto == null || requestDto.getMonthlySavingsAmount() == null || requestDto.getMonthlySavingsAmount() < 10_000L) {
            throw new IllegalArgumentException("적금 월 납입액은 1만원 이상이어야 합니다");
        } else if (requestDto.getMonthlySavingsDay() == null || requestDto.getMonthlySavingsDay() < 1 || requestDto.getMonthlySavingsDay() > 31) {
            throw new IllegalArgumentException("적금 자동이체일은 1일부터 31일 사이로 선택해주세요");
        } else if (!Boolean.TRUE.equals(requestDto.getAutoTerminationAcknowledged())) {
            throw new IllegalArgumentException("3일 내 미납 시 적금 계좌가 자동 해지된다는 내용에 동의해주세요");
        }

    }

    private void validateTimeDeposit(AccountCreateRequestDto requestDto) {
        if (requestDto == null || requestDto.getTimeDepositAmount() == null || requestDto.getTimeDepositAmount() < 10_000L) {
            throw new IllegalArgumentException("예금 금액은 1만원 이상이어야 합니다");
        } else if (requestDto.getMaturityMonths() == null || requestDto.getMaturityMonths() < 1 || requestDto.getMaturityMonths() > 24) {
            throw new IllegalArgumentException("예금 만기 기간은 1개월부터 24개월까지 선택할 수 있습니다");
        }

    }

    private void validateOpeningSource(Account source, Member member, long amount, String product) {
        if (!isOwnActiveChecking(source, member))
            throw new IllegalArgumentException("본인의 활성 입출금 계좌만 출금 계좌로 선택할 수 있습니다");
        if (source.getAmount() < amount)
            throw new IllegalArgumentException("선택한 입출금 계좌의 잔액이 " + product + " 금액보다 부족합니다");
    }

    private boolean isOwnActiveChecking(Account account, Member member) {
        return account != null && account.isOwnedBy(member)
                && account.getAccountType() == AccountType.DEPOSIT_WITHDRAWAL
                && account.getAccountStatus() == AccountStatus.ACTIVE;
    }

    private void validateAmount(Long amount) {
        if (amount == null || amount < 10_000L) throw new IllegalArgumentException("거래 금액은 1만원 이상이어야 합니다");
    }
}
