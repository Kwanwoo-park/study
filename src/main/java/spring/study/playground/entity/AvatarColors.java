package spring.study.playground.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Each non-null value is a 24-bit sRGB color. Null follows the outfit's preset. */
@Embeddable
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AvatarColors(
        @Column(name = "skin_rgb") Integer skin,
        @Column(name = "hair_rgb") Integer hairColor,
        @Column(name = "top_rgb") Integer top,
        @Column(name = "bottom_rgb") Integer bottom,
        @Column(name = "shoes_rgb") Integer shoes) {
    static final AvatarColors DEFAULTS = new AvatarColors(null, null, null, null, null);

    public AvatarColors {
        if (!valid(skin) || !valid(hairColor) || !valid(top) || !valid(bottom) || !valid(shoes)) {
            throw new IllegalArgumentException("RGB 색상값을 확인해 주세요.");
        }
    }

    private static boolean valid(Integer color) {
        return color == null || (color >= 0 && color <= 0xffffff);
    }
}
