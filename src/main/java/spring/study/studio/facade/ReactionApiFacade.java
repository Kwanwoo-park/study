package spring.study.studio.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.client.ChatChanges;
import spring.study.chat.entity.ChatRoom;
import spring.study.common.dto.Reactions;
import spring.study.favorite.component.BoardReactions;
import spring.study.member.entity.Member;
import spring.study.studio.social.MemberInteractions;
import spring.study.studio.social.RoomAccess;

import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
public class ReactionApiFacade {
    private final MemberInteractions interactions;
    private final RoomAccess access;
    private final BoardReactions boards;
    private final ChatChanges changes;

    @Transactional(readOnly = true)
    public Reactions reactions(Member viewer, String type, String key) {
        if ("board".equals(type)) return boards.read(viewer, boardId(key));
        chatRoom(viewer, type, key);
        return interactions.summary(viewer, key);
    }

    @Transactional
    public Reactions react(Member viewer, String type, String key, String emoji) {
        if ("board".equals(type)) return boards.set(viewer, boardId(key), emoji).reactions();
        ChatRoom room = chatRoom(viewer, type, key);
        Reactions result = interactions.react(viewer, key, emoji);
        changes.room(room, viewer, "REACTION", key);
        return result;
    }

    private long boardId(String key) {
        require(key.matches("[1-9][0-9]{0,17}"), "게시글 번호를 확인해 주세요.");
        return Long.parseLong(key);
    }

    private ChatRoom chatRoom(Member viewer, String type, String key) {
        if (!"chat".equals(type)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return access.messageRoom(viewer, key);
    }
}
