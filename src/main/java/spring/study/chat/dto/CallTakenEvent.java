package spring.study.chat.dto;

/** Stop ringing on the member's other devices when a call is answered or dismissed. */
public record CallTakenEvent(String email, String roomId, String callId) {}
