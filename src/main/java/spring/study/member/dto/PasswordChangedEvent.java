package spring.study.member.dto;

public record PasswordChangedEvent(Long memberId, String email) {}
