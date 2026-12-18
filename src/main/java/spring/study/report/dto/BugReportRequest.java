package spring.study.report.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BugReportRequest(
        @NotBlank(message = "제목을 입력해 주세요.")
        @Size(max = 100, message = "제목은 100자까지 입력할 수 있습니다.") String title,
        @Size(max = 100, message = "발생 화면은 100자까지 입력할 수 있습니다.") String screen,
        @NotBlank(message = "어떤 문제가 있었는지 입력해 주세요.")
        @Size(max = 2000, message = "상세 내용은 2,000자까지 입력할 수 있습니다.") String description,
        java.util.UUID traceId
) {
    public BugReportRequest(String title,String screen,String description) { this(title,screen,description,null); }
}
