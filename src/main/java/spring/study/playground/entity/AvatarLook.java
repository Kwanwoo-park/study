package spring.study.playground.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record AvatarLook(
        @Column(name = "skin_tone", nullable = false) int skin,
        @Column(name = "hair_style", nullable = false) int hair,
        @Column(name = "hair_color", nullable = false) int hairColor,
        @Column(name = "top_style", nullable = false) int top,
        @Column(name = "bottom_style", nullable = false) int bottom,
        @Column(name = "shoe_color", nullable = false) int shoes,
        @Column(name = "accessory", nullable = false) int accessory) {
    public static final AvatarLook DEFAULT = new AvatarLook(1, 0, 0, 0, 0, 0, 0);

    public AvatarLook {
        if (!valid(skin, 5) || !valid(hair, 4) || !valid(hairColor, 5) || !valid(top, 5)
                || !valid(bottom, 4) || !valid(shoes, 4) || !valid(accessory, 4)) {
            throw new IllegalArgumentException("옷장에서 제공하는 항목을 선택해 주세요.");
        }
    }

    private static boolean valid(int index, int count) {
        return index >= 0 && index < count;
    }
}
