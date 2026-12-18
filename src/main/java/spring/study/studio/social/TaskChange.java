package spring.study.studio.social;

import java.time.LocalDate;

public record TaskChange(String body, long assignee, LocalDate due, String state, long revision) {
}
