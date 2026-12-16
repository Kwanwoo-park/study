package spring.study.playground.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import spring.study.member.entity.Member;

import java.util.HashMap;
import java.util.Map;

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
    private AvatarLook look = AvatarLook.DEFAULT;

    @ElementCollection
    @CollectionTable(name = "roof_preset", joinColumns = @JoinColumn(name = "member_id"))
    @MapKeyColumn(name = "slot_no")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Map<Integer, AvatarLook> outfits = new HashMap<>();

    public void store(int slot, AvatarLook outfit) {
        if (slot < 1 || slot > 3) throw new IllegalArgumentException("옷장 칸을 선택해 주세요.");
        outfits.put(slot, outfit.mergeWith(look));
    }

    public Map<Integer, AvatarLook> outfits() {
        return Map.copyOf(outfits);
    }

    @Embedded
    private AvatarPosition position;

    // A 24-code-point name can occupy 48 UTF-16 units.
    @Column(name = "character_name", length = 48)
    private String characterName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "battle_element", length = 16)
    private BattleElement element;

    public PlaygroundAvatar(Member member) {
        this.member = member;
    }

    // Existing avatars get their first element under the same owner lock as new ones.
    public void assignElement() {
        if (element == null) element = BattleElement.random();
    }

    public void wear(AvatarLook look) {
        this.look = look.mergeWith(this.look);
    }

    public void rename(String name) {
        characterName = name;
    }

    public void moveTo(AvatarPosition position) {
        this.position = position;
    }

    public AvatarProfile profile() {
        return new AvatarProfile(look, characterName, position, element);
    }
}
