package spring.study.chat.dto;

import java.util.List;

public record ChatRoomDetailsResponse(String roomId, String name, List<ChatRoomParticipant> participants, boolean direct,
                                      String alias, String groupName, boolean canRename,
                                      int participantCount, boolean showParticipantCount) {
}
