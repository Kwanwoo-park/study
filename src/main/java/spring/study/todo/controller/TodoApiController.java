package spring.study.todo.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.todo.dto.TodoCompletionRequestDto;
import spring.study.todo.dto.TodoDueDateRequestDto;
import spring.study.todo.dto.TodoRequestDto;
import spring.study.todo.entity.TodoDueFilter;
import spring.study.todo.facade.TodoApiFacade;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/todo")
public class TodoApiController {
    private final TodoApiFacade todoApiFacade;
    private final JwtManager jwtManager;
    private final CommonApiFacade commonApiFacade;

    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) Boolean completed,
                                  @RequestParam(required = false) TodoDueFilter due,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        Member member = jwtManager.requireMember();
        return todoApiFacade.list(member, completed, due, page, size);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@PathVariable Long id) {
        Member member = jwtManager.requireMember();
        return todoApiFacade.detail(id, member);
    }

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody TodoRequestDto dto, BindingResult errors) {
        Member member = jwtManager.requireMember();
        if (errors.hasErrors()) return commonApiFacade.validationFailure(errors, "할 일을 확인해주세요");

        return todoApiFacade.create(dto, member);
    }

    @PostMapping("/series")
    public ResponseEntity<?> createSeries(@Valid @RequestBody TodoRequestDto dto, BindingResult errors) {
        if (dto.frequency() == null) errors.rejectValue("frequency", "required", "반복 주기를 선택해주세요");
        return create(dto, errors);
    }

    @DeleteMapping("/series/{id}")
    public ResponseEntity<?> stopSeries(@PathVariable long id) {
        Member member = jwtManager.requireMember();
        return todoApiFacade.stopSeries(id, member);
    }

    @PatchMapping("/{id}/due-date")
    public ResponseEntity<?> updateDueDate(@PathVariable Long id, @RequestBody TodoDueDateRequestDto dto) {
        Member member = jwtManager.requireMember();
        return todoApiFacade.updateDates(id, dto.startDate(), dto.dueDate(), member);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id, @Valid @RequestBody TodoRequestDto dto,
                                    BindingResult errors) {
        Member member = jwtManager.requireMember();
        if (errors.hasErrors()) return commonApiFacade.validationFailure(errors, "할 일을 확인해주세요");

        return todoApiFacade.update(id, dto.content(), member);
    }

    @PatchMapping("/{id}/completion")
    public ResponseEntity<?> updateCompletion(@PathVariable Long id, @Valid @RequestBody TodoCompletionRequestDto dto,
                                              BindingResult errors) {
        Member member = jwtManager.requireMember();
        if (errors.hasErrors()) return commonApiFacade.validationFailure(errors, "완료 여부를 확인해주세요");

        return todoApiFacade.updateCompletion(id, dto.completed(), member);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        Member member = jwtManager.requireMember();
        return todoApiFacade.delete(id, member);
    }
}
