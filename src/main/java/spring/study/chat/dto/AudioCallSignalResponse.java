package spring.study.chat.dto;

import spring.study.chat.domain.AudioCall;

public record AudioCallSignalResponse(String callId, String roomId, AudioCallSignalType type, String senderEmail,
                                      String senderName, String sdp, String candidate, String sdpMid,
                                      Integer sdpMLineIndex, String targetEmail, String error, boolean video,
                                      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                      java.util.List<Peer> joined) {
    public record Peer(String email, String name) {}

    public static AudioCallSignalResponse resumed(AudioCall call) {
        return new AudioCallSignalResponse(call.callId(), call.roomId(), AudioCallSignalType.RESUMED,
                null, null, null, null, null, null, null, null, call.video(),
                call.joinedParticipants().stream().map(p -> new Peer(p.email(), p.name())).toList());
    }

    public static AudioCallSignalResponse media(AudioCall call, String email, String state) {
        return new AudioCallSignalResponse(call.callId(), call.roomId(), AudioCallSignalType.MEDIA, email,
                call.nameOf(email), state, null, null, null, null, null, call.video(), null);
    }

    public static AudioCallSignalResponse incoming(AudioCall call) {
        return new AudioCallSignalResponse(call.callId(), call.roomId(), AudioCallSignalType.CALL,
                call.initiatorEmail(), call.initiatorName(), null, null, null, null, null, null, call.video(), null);
    }

    public static AudioCallSignalResponse from(AudioCallSignalRequest request, AudioCall call, String senderEmail) {
        return new AudioCallSignalResponse(call.callId(), call.roomId(), request.type(), senderEmail,
                call.nameOf(senderEmail), request.sdp(), request.candidate(), request.sdpMid(),
                request.sdpMLineIndex(), request.targetEmail(), null, call.video(), null);
    }

    public static AudioCallSignalResponse error(AudioCallSignalRequest request, String message) {
        if (request == null) {
            return new AudioCallSignalResponse(null, null, null, null, null, null, null, null, null, null, message, false, null);
        }

        return new AudioCallSignalResponse(
                request.callId(), request.roomId(), request.type(), null, null, null, null, null, null, request.targetEmail(), message, false, null);
    }

    public static AudioCallSignalResponse disconnected(AudioCall call, String disconnectedMemberEmail) {
        return participantEvent(call, AudioCallSignalType.DISCONNECTED, disconnectedMemberEmail, null);
    }

    public static AudioCallSignalResponse accepted(AudioCall call) {
        return participantEvent(call, AudioCallSignalType.ACCEPTED, null, null);
    }

    public static AudioCallSignalResponse adminTerminated(AudioCall call) {
        return participantEvent(call, AudioCallSignalType.ADMIN_TERMINATED, null, null);
    }

    public static AudioCallSignalResponse participantEvent(AudioCall call, AudioCallSignalType type, String participantEmail, String participantName) {
        return new AudioCallSignalResponse(call.callId(), call.roomId(), type, participantEmail, participantName,
                null, null, null, null, null, null, call.video(), null);
    }
}
