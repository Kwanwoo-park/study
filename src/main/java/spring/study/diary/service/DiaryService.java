package spring.study.diary.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.activity.Activity;
import spring.study.activity.Activity.Kind;
import spring.study.common.component.PageQueries;
import spring.study.common.search.KeyboardSearch;
import spring.study.diary.dto.DiaryListResponseDto;
import spring.study.diary.dto.DiaryRequestDto;
import spring.study.diary.dto.DiaryResponseDto;
import spring.study.diary.entity.Diary;
import spring.study.diary.repository.DiaryRepository;
import spring.study.member.entity.Member;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class DiaryService {
    public static final int LIST_PAGE_SIZE = 30;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "registerTime", "id");

    private final DiaryRepository diaryRepository;
    private final ApplicationEventPublisher activityEvents;

    @Transactional
    public DiaryResponseDto save(Diary diary) {
        return new DiaryResponseDto(diaryRepository.save(diary));
    }

    @Transactional
    public Diary create(DiaryRequestDto requestDto, Member member) {
        Diary saved = diaryRepository.save(requestDto.toEntity(member));
        activityEvents.publishEvent(Activity.personal(Kind.DIARY, member.getId()));
        return saved;
    }

    @Transactional(readOnly = true)
    public DiaryResponseDto findDetail(Long id, Member member) {
        return new DiaryResponseDto(findByIdAndMember(id, member));
    }

    @Transactional(readOnly = true)
    public Diary findByIdAndMember(Long id, Member member) {
        if (member == null || member.getId() == null) {
            throw new AccessDeniedException("로그인이 필요합니다");
        }
        return diaryRepository.findByIdAndMember(id, member).orElseThrow(() -> new IllegalArgumentException("존재하지 않는 일기입니다"));
    }

    @Transactional(readOnly = true)
    public Page<DiaryListResponseDto> findPage(Member member, String title, int page, int size) {
        if (member == null || member.getId() == null) {
            throw new AccessDeniedException("로그인이 필요합니다");
        }
        if (!PageQueries.validOffset(page, size)) {
            throw new IllegalArgumentException("페이지와 조회 개수를 확인해 주세요");
        }

        PageRequest request = PageRequest.of(page, size, NEWEST_FIRST);
        return title == null || title.isBlank()
                ? diaryRepository.findByMember(member, request)
                : diaryRepository.searchByTitle(member, KeyboardSearch.containsPatterns(title.trim()), request);
    }

    @Transactional(readOnly = true)
    public Page<DiaryListResponseDto> findForWeek(Member member, LocalDate start, LocalDate end) {
        return diaryRepository.findByMemberAndRegisterTimeGreaterThanEqualAndRegisterTimeLessThan(
                member, start.atStartOfDay(), end.atStartOfDay(),
                PageRequest.of(0, 100, NEWEST_FIRST));
    }

    @Transactional
    public void delete(Diary diary) {
        diaryRepository.delete(diary);
    }

    @Transactional
    public void deleteByMember(Member member) {
        diaryRepository.deleteByMember(member);
    }
}
