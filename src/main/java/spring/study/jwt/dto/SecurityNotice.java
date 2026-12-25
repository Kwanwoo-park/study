package spring.study.jwt.dto;

/** A missing client denotes a password reset or change. */
public record SecurityNotice(Long memberId, String email, String client) {}
