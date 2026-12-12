package spring.study.todo.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.member.entity.Member;
import spring.study.todo.entity.TodoFrequency;
import spring.study.todo.entity.TodoSeries;
import spring.study.todo.repository.TodoSeriesRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TodoSeriesService {
    private final TodoSeriesRepository series;

    @Transactional(propagation = Propagation.MANDATORY)
    public TodoSeries start(Member member, String content, String source, TodoFrequency frequency, LocalDate firstDue) {
        return series.save(new TodoSeries(member, content, source, frequency, firstDue));
    }

    @Transactional(readOnly = true)
    public List<Long> dueIds(LocalDate date, long afterId, PageRequest page) {
        return series.findDueIds(date, afterId, page);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<TodoSeries> lock(long id) {
        return series.findLockedById(id);
    }

    @Transactional
    public void stop(long id, Member member) {
        series.findLockedByIdAndMember(id, member)
                .orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 반복 할 일입니다")).stop();
    }
}
