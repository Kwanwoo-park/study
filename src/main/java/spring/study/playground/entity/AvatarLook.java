package spring.study.playground.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;

import java.util.ArrayList;
import java.util.List;

@Embeddable
public record AvatarLook(
        @Column(name = "skin_tone", nullable = false) int skin,
        @Column(name = "hair_style", nullable = false) int hair,
        @Column(name = "hair_color", nullable = false) int hairColor,
        @Column(name = "top_style", nullable = false) int top,
        @Column(name = "bottom_style", nullable = false) int bottom,
        @Column(name = "shoe_color", nullable = false) int shoes,
        @Column(name = "accessory", nullable = false) int accessory,
        @JsonIgnore @Column(name = "accessory_mask") Integer accessoryMask,
        @Embedded @JsonInclude(JsonInclude.Include.NON_NULL) AvatarColors colors) {
    private static final int ACCESSORY_COUNT = 3;
    public static final AvatarLook DEFAULT = new AvatarLook(1, 0, 0, 0, 0, 0, 0);

    public AvatarLook(int skin, int hair, int hairColor, int top, int bottom, int shoes, int accessory) {
        this(skin, hair, hairColor, top, bottom, shoes, accessory, null);
    }

    public AvatarLook(int skin, int hair, int hairColor, int top, int bottom, int shoes, int accessory, Integer mask) {
        this(skin, hair, hairColor, top, bottom, shoes, accessory, mask, null);
    }

    public AvatarLook {
        if (!valid(skin, 5) || !valid(hair, 4) || !valid(hairColor, 5) || !valid(top, 5)
                || !valid(bottom, 4) || !valid(shoes, 4) || !valid(accessory, ACCESSORY_COUNT + 1)
                || (accessoryMask != null && !valid(accessoryMask, 1 << ACCESSORY_COUNT))) {
            throw new IllegalArgumentException("옷장에서 제공하는 항목을 선택해 주세요.");
        }
    }

    public static int accessoryBit(int id) {
        if (id < 1 || id > ACCESSORY_COUNT) throw new IllegalArgumentException("옷장에 있는 액세서리를 선택해 주세요.");
        return 1 << (id - 1);
    }

    public static int firstAccessory(int mask) {
        return mask == 0 ? 0 : Integer.numberOfTrailingZeros(mask) + 1;
    }

    private int wornMask() {
        if (accessoryMask != null) return accessoryMask;
        return accessory == 0 ? 0 : accessoryBit(accessory);
    }

    @JsonProperty("accessories")
    public List<Integer> accessories() {
        int mask = wornMask();
        List<Integer> worn = new ArrayList<>();
        for (int id = 1; id <= ACCESSORY_COUNT; id++) {
            if ((mask & accessoryBit(id)) != 0) worn.add(id);
        }
        return worn;
    }

    AvatarLook mergeWith(AvatarLook previous) {
        Integer mask = accessoryMask;
        if (mask == null && accessory == previous.accessory) {
            // A single-select client changed only the clothes or name.
            mask = previous.accessoryMask;
        } else if (mask != null && mask == previous.wornMask() && accessory != firstAccessory(mask)) {
            // Older tabs can echo the unchanged list alongside a new single choice.
            mask = null;
        }
        int primary = mask == null ? accessory : firstAccessory(mask);
        // Older clients omit colors. An explicit empty selection restores all presets.
        AvatarColors next = colors == null ? previous.colors : colors;
        if (AvatarColors.DEFAULTS.equals(next)) next = null;
        return new AvatarLook(skin, hair, hairColor, top, bottom, shoes, primary, mask, next);
    }

    private static boolean valid(int index, int count) {
        return index >= 0 && index < count;
    }
}
