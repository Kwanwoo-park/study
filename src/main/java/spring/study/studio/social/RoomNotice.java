package spring.study.studio.social;

import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;

import java.util.List;

public record RoomNotice(List<Member> recipients, String message, Group group, String roomId, String targetId) {
}
