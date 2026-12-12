package spring.study.playground.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.playground.component.AvatarNamePolicy;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.entity.PlaygroundAvatar;
import spring.study.playground.service.AvatarService;

@Service
@RequiredArgsConstructor
public class AvatarFacade {
    private final AvatarService avatars;
    private final AvatarNamePolicy names;

    @Transactional
    public AvatarProfile save(Long memberId, AvatarLook look, String requestedName) {
        PlaygroundAvatar avatar = avatars.lockForEdit(memberId);
        // Older clients send only the outfit. An explicitly blank name restores the default.
        if (requestedName != null) avatar.rename(names.validate(requestedName));
        avatar.wear(look);
        return avatars.save(avatar);
    }
}
