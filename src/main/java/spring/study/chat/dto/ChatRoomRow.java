package spring.study.chat.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.member.entity.Member;

import java.util.Comparator;
import java.util.List;
import java.util.StringJoiner;
import java.util.stream.Collectors;

public record ChatRoomRow(ChatRoom room, List<Member> participants, long unreadCount, String firstReplyId,
                          @JsonIgnore String alias) {
    public ChatRoomRow(ChatRoom room, List<Member> participants, long unreadCount) {
        this(room, participants, unreadCount, null, null);
    }

    public static ChatRoomRow forViewer(ChatRoom room, Member viewer, List<ChatRoomMember> memberships,
                                        long unreadCount, String firstReplyId) {
        String alias = memberships.stream()
                .filter(m -> m.getMember().getId().equals(viewer.getId()))
                .findFirst().map(ChatRoomMember::getTitleAlias).orElse(null);
        List<Member> peers = memberships.stream()
                .filter(m -> !m.getMember().getId().equals(viewer.getId()))
                .sorted(Comparator.comparing(ChatRoomMember::getJoinedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(m -> m.getMember().getId()))
                .map(ChatRoomMember::getMember).toList();
        return new ChatRoomRow(room, peers, unreadCount, firstReplyId, alias);
    }

    public List<Member> preview() {
        return participants.subList(0, Math.min(4, participants.size()));
    }

    public String previewName() {
        return preview().stream().map(Member::getName).collect(Collectors.joining(" "));
    }

    public String title() {
        if (room.groupName() != null) {
            return ChatRoomTitle.resolve(room.groupName(), alias, participants, Member::getName);
        }
        String peer = participants.stream().filter(p -> room.belongsToPair(p.getId(), p.getEmail()))
                .findFirst().map(Member::getName).orElse(null);
        return ChatRoomTitle.direct(alias, peer);
    }

    public boolean showParticipantCount() {
        return ChatRoomTitle.showCount(room.groupName(), alias);
    }

    public int participantCount() {
        return participants.size() + 1;
    }

    public String searchNames() {
        StringJoiner terms = new StringJoiner(" ");
        if (alias != null) terms.add(alias);
        if (room.groupName() != null && !room.groupName().isBlank()) terms.add(room.groupName());
        participants.stream().map(Member::getName).forEach(terms::add);
        return terms.toString();
    }

    public String profileClass(int index) {
        return switch (participants.size()) {
            case 1 -> "profile";
            case 2 -> "profile2";
            case 3 -> index == 2 ? "profile1" : "profile3";
            default -> "profile3";
        };
    }
}
