package spring.study.chat.dto;

public record AudioCallSignalRequest(String callId, String roomId, AudioCallSignalType type, String sdp,
                                     String candidate, String sdpMid, Integer sdpMLineIndex, String targetEmail, Boolean video) {
    public AudioCallSignalRequest(String callId, String roomId, AudioCallSignalType type, String sdp,
                                  String candidate, String sdpMid, Integer sdpMLineIndex, String targetEmail) {
        this(callId, roomId, type, sdp, candidate, sdpMid, sdpMLineIndex, targetEmail, null);
    }

    public AudioCallSignalRequest(String callId, String roomId, AudioCallSignalType type, String sdp,
                                  String candidate, String sdpMid, Integer sdpMLineIndex) {
        this(callId, roomId, type, sdp, candidate, sdpMid, sdpMLineIndex, null, null);
    }
}
