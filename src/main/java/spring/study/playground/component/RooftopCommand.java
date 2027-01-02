package spring.study.playground.component;

import com.fasterxml.jackson.databind.JsonNode;
import spring.study.playground.entity.AvatarLook;

import java.util.List;
import java.util.Map;
import java.util.Set;

// Validate each payload only when its action is dispatched, after the corresponding access checks.
final class RooftopCommand {
    static final int SIGNAL_BYTES = 32 * 1024;
    private static final int ACTION_BYTES = 2048;
    private static final Set<String> VOICE_ACTIONS = Set.of("voiceJoin", "voiceLeave", "voiceSignal");
    private static final Set<String> PAUSED_ACTIONS = Set.of("chat", "wear", "savePreset", "lights", "battle");

    private final JsonNode data;
    private final String type;

    RooftopCommand(JsonNode data) {
        this.data = data;
        this.type = text("type");
    }

    String type() {
        return type;
    }

    boolean pausedDuringMaintenance() {
        return PAUSED_ACTIONS.contains(type);
    }

    boolean tooLarge(int bytes) {
        return !"voiceSignal".equals(type) && bytes > ACTION_BYTES;
    }

    boolean isVoice() {
        return VOICE_ACTIONS.contains(type);
    }

    String errorType() {
        return switch (type) {
            case "history" -> "historyError";
            case "battle" -> "battleError";
            default -> "error";
        };
    }

    String text(String key) {
        if (data == null || !data.path(key).isTextual()) throw new IllegalArgumentException("입력값을 확인해 주세요.");
        return data.path(key).textValue();
    }

    String optionalText(String key) {
        return data.has(key) ? text(key) : null;
    }

    double axis(String key) {
        JsonNode value = data.path(key);
        if (!value.isNumber() || !Double.isFinite(value.doubleValue()) || Math.abs(value.doubleValue()) > 1) {
            throw new IllegalArgumentException("이동 방향이 올바르지 않습니다.");
        }
        return value.doubleValue();
    }

    int battleTurn() {
        JsonNode turn = data.path("turn");
        if (!turn.isInt()) throw new IllegalArgumentException("턴 번호를 확인해 주세요.");
        return turn.intValue();
    }

    int presetSlot() {
        return data.path("slot").asInt();
    }

    AvatarLook outfit() {
        return OutfitReader.read(data.path("look"));
    }

    int voiceRound() {
        JsonNode round = data.path("round");
        if (!round.isInt() || round.intValue() <= 0) throw new IllegalArgumentException("음성 참여 정보를 확인해 주세요.");
        return round.intValue();
    }

    String retryTarget() {
        return data.path("to").asText();
    }

    Map<String, String> voiceSignal(String from, String to) {
        String kind = text("kind");
        String sdp = text("sdp");
        if (!validVoiceSignal(kind, sdp)) {
            throw new IllegalArgumentException("음성 연결 정보를 확인해 주세요.");
        }
        return Map.of("from", from, "to", to, "kind", kind, "sdp", sdp);
    }

    private static boolean validVoiceSignal(String kind, String sdp) {
        if (!kind.equals("offer") && !kind.equals("answer")) return false;
        if (sdp.length() > 24 * 1024 || !sdp.startsWith("v=0")) return false;
        List<String> media = sdp.lines().filter(line -> line.startsWith("m=")).limit(2).toList();
        return media.size() == 1 && media.get(0).startsWith("m=audio ");
    }
}
