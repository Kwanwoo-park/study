package spring.study.playground.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

@Entity
@Table(name = "playground_avatar")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlaygroundAvatar {
    @Id
    @Column(name = "member_id")
    private Long id;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    @Embedded
    @Getter
    private AvatarLook look;

    public PlaygroundAvatar(Member member, AvatarLook look) {
        this.member = member;
        this.look = look;
    }

    public void wear(AvatarLook look) {
        this.look = look;
    }
}
