package spring.study.chat.dto;

import java.util.List;
import java.util.function.Function;

/** Viewer-specific names are computed at read time and never written to the room. */
public final class ChatRoomTitle {
    private ChatRoomTitle() {}

    public static String direct(String alias, String peer) {
        if (!blank(alias)) return alias;
        return blank(peer) ? "1대1 대화" : peer;
    }

    /** Peers exclude the viewer and are ordered by membership, oldest first. */
    public static <T> String resolve(String groupName, String alias, List<T> peers, Function<T, String> name) {
        if (!blank(alias)) return alias;
        if (!blank(groupName)) return groupName;
        String first = peers.isEmpty() ? null : name.apply(peers.get(0));
        if (groupName == null) return direct(alias, first);
        if (peers.isEmpty()) return "나만 남은 채팅방";
        if (peers.size() == 1) return participant(first);
        String names = participant(first) + ", " + participant(name.apply(peers.get(1)));
        return peers.size() == 2 ? names : names + " 외 " + (peers.size() - 2) + "명";
    }

    public static boolean showCount(String groupName, String alias) {
        return groupName != null && (!groupName.isBlank() || !blank(alias));
    }

    private static String participant(String name) {
        return blank(name) ? "참여자" : name;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
