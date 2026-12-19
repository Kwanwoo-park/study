package spring.study.studio.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.Member;
import spring.study.studio.MemberMark.Kind;
import spring.study.studio.social.MemberInteractions;
import spring.study.studio.social.MemberInteractions.Reactions;
import spring.study.studio.social.RoomAccess;

import static spring.study.studio.Checks.allowed;
import static spring.study.studio.Checks.require;
import static spring.study.studio.MemberMark.Kind.BOARD_EMOJI;
import static spring.study.studio.MemberMark.Kind.CHAT_EMOJI;

@Service
@RequiredArgsConstructor
public class ReactionFacade {
    @org.springframework.beans.factory.annotation.Autowired
    private spring.study.chat.client.ChatChanges changes;

    private final MemberInteractions interactions;
    private final RoomAccess access;
    private final VisibilityAccessPolicy visibility;

    @Transactional(readOnly = true)
    public Reactions reactions(Member viewer, String type, String key) {
        return interactions.summary(viewer, target(viewer, type, key), key);
    }

    @Transactional
    public Reactions react(Member viewer, String type, String key, String emoji) {
        var result = interactions.react(viewer, target(viewer, type, key), key, emoji);
        if (changes != null && "chat".equals(type)) changes.room(access.messageRoom(viewer,key),viewer,"REACTION",key);
        return result;
    }

    private Kind target(Member viewer, String type, String key) {
        return switch (type) {
            case "board" -> {
                require(key.matches("[1-9][0-9]{0,17}"), "게시글 번호를 확인해 주세요.");
                allowed(visibility.canViewBoard(interactions.board(Long.parseLong(key)), viewer));
                yield BOARD_EMOJI;
            }
            case "chat" -> {
                access.messageRoom(viewer, key);
                yield CHAT_EMOJI;
            }
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }
}
