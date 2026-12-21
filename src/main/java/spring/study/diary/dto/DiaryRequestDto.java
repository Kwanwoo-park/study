package spring.study.diary.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import spring.study.diary.entity.Diary;
import spring.study.member.entity.Member;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties("visibility") // Older clients may still submit this field.
public class DiaryRequestDto {
    private Long id;

    @NotBlank
    @Size(max = 200)
    private String title;

    @NotNull
    private String content;

    @Valid
    private List<DiaryImageRequestDto> images;

    @Builder
    public DiaryRequestDto(Long id, String title, String content, List<DiaryImageRequestDto> images) {
        this.id = id;
        this.title = title;
        this.content = content;
        this.images = images;
    }

    public Diary toEntity(Member member) {
        return Diary.builder()
                .member(member)
                .title(title)
                .content(content)
                .build();
    }
}
