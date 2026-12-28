package spring.study.playground.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.playground.entity.AvatarPosition;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.entity.PlaygroundAvatar;
import spring.study.playground.repository.PlaygroundAvatarRepository;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class AvatarService {
    private final PlaygroundAvatarRepository avatars;

    @Transactional
    public AvatarProfile load(Long id) {
        PlaygroundAvatar avatar = lockForEdit(id);
        return avatars.save(avatar).profile();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PlaygroundAvatar lockForEdit(Long id) {
        Member owner = avatars.lockOwner(id).orElseThrow();
        if (owner.isAccessBlocked()) throw new IllegalStateException("이용이 제한된 회원입니다.");
        return avatarOf(owner);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AvatarProfile save(PlaygroundAvatar avatar) {
        return avatars.save(avatar).profile();
    }

    // A socket can also close in an after-commit listener for a revoked session.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void savePosition(long id, AvatarPosition position) {
        avatars.lockOwner(id).ifPresent(owner -> {
            PlaygroundAvatar avatar = avatarOf(owner);
            avatar.moveTo(position);
            avatars.save(avatar);
        });
    }

    @Transactional(readOnly = true)
    public Map<Integer, AvatarLook> outfits(long id) {
        return avatars.findById(id).map(PlaygroundAvatar::outfits).orElseGet(Map::of);
    }

    private PlaygroundAvatar avatarOf(Member owner) {
        PlaygroundAvatar avatar = avatars.findById(owner.getId()).orElseGet(() -> new PlaygroundAvatar(owner));
        avatar.assignElement();
        return avatar;
    }
}
