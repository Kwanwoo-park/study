package spring.study.diary.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import spring.study.common.entity.CommonVisibility;

import java.time.LocalDateTime;

@Getter
@RequiredArgsConstructor
public class DiaryListResponseDto {
    private final Long id;
    private final String title;
    private final LocalDateTime registerTime;

    // A projection bypasses Diary's @PostLoad normalization of pre-migration rows.
    public CommonVisibility getVisibility() {
        return CommonVisibility.PRIVATE;
    }
}
