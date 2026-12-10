package spring.study.playground.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.PlaygroundAvatar;
import spring.study.playground.repository.PlaygroundAvatarRepository;

@Service
@RequiredArgsConstructor
public class AvatarService {
    private final PlaygroundAvatarRepository avatars;

    @Transactional(readOnly = true)
    public AvatarLook load(Long id) {
        return avatars.findById(id).map(PlaygroundAvatar::getLook).orElse(AvatarLook.DEFAULT);
    }

    @Transactional
    public void save(Long id, AvatarLook look) {
        Member owner = avatars.lockOwner(id).orElseThrow();
        if (owner.isAccessBlocked()) throw new IllegalStateException("이용이 제한된 회원입니다.");
        avatars.findById(id).ifPresentOrElse(avatar -> avatar.wear(look),
                () -> avatars.save(new PlaygroundAvatar(owner, look)));
    }
}
