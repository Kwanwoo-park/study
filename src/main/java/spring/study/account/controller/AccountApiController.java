package spring.study.account.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.account.dto.AccountCreateRequestDto;
import spring.study.account.dto.AccountRequestDto;
import spring.study.account.dto.AccountTerminationRequestDto;
import spring.study.account.dto.AccountTranDto;
import spring.study.account.facade.AccountApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/account")
public class AccountApiController {
    private final JwtManager jwtManager;
    private final AccountApiFacade accountApiFacade;

    @PostMapping("/create")
    public ResponseEntity<?> createAccount(@RequestBody AccountCreateRequestDto requestDto) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.create(member, requestDto);
    }

    @GetMapping("/list")
    public ResponseEntity<?> getAccountList() {
        Member member = jwtManager.requireMember();
        return accountApiFacade.getList(member);
    }

    @PatchMapping("/tran")
    public ResponseEntity<?> tranAccount(@RequestBody AccountTranDto dto) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.tranAccount(dto, member);
    }

    @PostMapping("/tran/receipt")
    public ResponseEntity<?> transferReceipt(@RequestBody AccountTranDto dto) {
        return accountApiFacade.transferReceipt(dto, jwtManager.requireMember());
    }

    @PatchMapping("/deposit")
    public ResponseEntity<?> deposit(@RequestBody AccountTranDto dto) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.deposit(dto, member);
    }

    @PatchMapping("/change/name")
    public ResponseEntity<?> changeAccountName(@RequestBody AccountRequestDto dto) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.changeAccountName(dto, member);
    }

    @DeleteMapping("/delete")
    public ResponseEntity<?> deleteAccount(@RequestParam String account) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.delete(account, member);
    }

    @PostMapping("/{account}/terminate")
    public ResponseEntity<?> terminateAccount(@PathVariable String account, @RequestBody AccountTerminationRequestDto dto) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.terminate(account, dto.getSettlementAccount(), member);
    }

    @GetMapping("/{account}/termination-preview")
    public ResponseEntity<?> previewTermination(@PathVariable String account, @RequestParam String settlementAccount) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.previewTermination(account, settlementAccount, member);
    }

    @GetMapping("/transactions")
    public ResponseEntity<?> getTransactions(@RequestParam String account, @RequestParam(defaultValue = "0") int page) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.getListByAccount(account, page, member);
    }

    @PatchMapping("/transactions/{id}/cancel")
    public ResponseEntity<?> cancelTransaction(@PathVariable Long id) {
        Member member = jwtManager.requireMember();
        return accountApiFacade.cancel(id, member);
    }
}
