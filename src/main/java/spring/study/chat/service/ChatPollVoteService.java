package spring.study.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.dto.ChatPollResponse;
import spring.study.chat.dto.ChatPollVoteCount;
import spring.study.chat.entity.ChatPoll;
import spring.study.chat.entity.ChatPollVote;
import spring.study.chat.repository.ChatPollVoteRepository;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ChatPollVoteService {
    private final ChatPollVoteRepository votes;

    @Transactional(readOnly = true)
    public List<ChatPollVoteCount> counts(List<Long> pollIds) {
        return votes.counts(pollIds);
    }

    @Transactional(readOnly = true)
    public List<ChatPollVote> choices(Member member, List<Long> pollIds) {
        return votes.findByMemberAndPollIdIn(member, pollIds);
    }

    @Transactional(readOnly = true)
    public List<ChatPollResponse> results(List<ChatPoll> list, Member member) {
        if (list.isEmpty()) return List.of();
        List<Long> ids = list.stream().map(ChatPoll::getId).toList();
        Map<Long, List<Long>> totals = new HashMap<>();
        for (ChatPoll poll : list) {
            totals.put(poll.getId(), new ArrayList<>(Collections.nCopies(poll.getOptions().size(), 0L)));
        }
        for (ChatPollVoteCount count : counts(ids)) {
            totals.get(count.pollId()).set(count.optionIndex(), count.count());
        }
        Map<Long, Integer> selections = new HashMap<>();
        for (ChatPollVote vote : choices(member, ids)) {
            selections.put(vote.getPoll().getId(), vote.getOptionIndex());
        }
        LocalDateTime now = LocalDateTime.now();
        return list.stream().map(poll -> new ChatPollResponse(poll.getId(), poll.getTitle(), List.copyOf(poll.getOptions()),
                totals.get(poll.getId()), selections.get(poll.getId()), poll.getEndsAt(), poll.isClosed(now))).toList();
    }

    @Transactional
    public void vote(ChatPoll poll, Member member, int optionIndex) {
        votes.findByMemberAndPoll(member, poll).ifPresentOrElse(
                vote -> vote.changeChoice(optionIndex),
                () -> votes.save(new ChatPollVote(poll, member, optionIndex)));
    }
}
