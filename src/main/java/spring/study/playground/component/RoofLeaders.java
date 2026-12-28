package spring.study.playground.component;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import spring.study.common.cache.Rankings;
import spring.study.playground.repository.RoofRecordRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
class RoofLeaders {
    private final RoofRecordRepository records;
    private final Rankings ranks;

    record Result(long id, String name, long wins) {}

    List<Result> top(String name, LocalDateTime start, LocalDateTime end, int limit) {
        List<Rankings.Score> scores = ranks.top(name,30,() -> records.weekly(start,end,PageRequest.of(0,10)).stream()
                .map(r -> new Rankings.Score(r.getPlayer(),r.getWins())).toList());
        if (scores.isEmpty()) return List.of();
        Map<Long, String> names = records.names(scores.stream().map(Rankings.Score::id).toList()).stream()
                .collect(Collectors.toMap(RoofRecordRepository.Player::getPlayer,RoofRecordRepository.Player::getName));
        return scores.stream().filter(r -> names.containsKey(r.id())).limit(limit)
                .map(r -> new Result(r.id(),names.get(r.id()),r.points())).toList();
    }
}
