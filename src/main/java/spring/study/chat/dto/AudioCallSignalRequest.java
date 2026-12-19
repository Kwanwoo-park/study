package spring.study.chat.dto;

public record AudioCallSignalRequest(String callId, String roomId, AudioCallSignalType type, String sdp,
                                     String candidate, String sdpMid, Integer sdpMLineIndex, String targetEmail, Boolean video,
                                     String resumeKey) {
    public AudioCallSignalRequest(String callId, String roomId, AudioCallSignalType type, String sdp,
                                  String candidate, String sdpMid, Integer sdpMLineIndex, String targetEmail, Boolean video) {
        this(callId, roomId, type, sdp, candidate, sdpMid, sdpMLineIndex, targetEmail, video, null);
    }

    @Override public String toString() {
        return "AudioCallSignalRequest[type=" + type + "]";
    }

    public AudioCallSignalRequest(String callId, String roomId, AudioCallSignalType type, String sdp,
                                  String candidate, String sdpMid, Integer sdpMLineIndex, String targetEmail) {
        this(callId, roomId, type, sdp, candidate, sdpMid, sdpMLineIndex, targetEmail, null);
    }

    public AudioCallSignalRequest(String callId, String roomId, AudioCallSignalType type, String sdp,
                                  String candidate, String sdpMid, Integer sdpMLineIndex) {
        this(callId, roomId, type, sdp, candidate, sdpMid, sdpMLineIndex, null, null);
    }
}
