package spring.study.member.dto;

import org.springframework.data.domain.Slice;
import spring.study.common.dto.PageView;

import java.util.List;

public record MemberSearchPage(long result, List<MemberSearchResponseDto> list, Long nextBeforeId) {
    public static MemberSearchPage from(Slice<MemberSearchResponseDto> page) {
        return new MemberSearchPage(10L, page.getContent(), PageView.nextBeforeId(page, MemberSearchResponseDto::id));
    }
}
