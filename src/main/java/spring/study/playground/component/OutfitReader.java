package spring.study.playground.component;

import com.fasterxml.jackson.databind.JsonNode;
import spring.study.playground.entity.AvatarColors;
import spring.study.playground.entity.AvatarLook;

final class OutfitReader {
    private OutfitReader() {}

    static AvatarLook read(JsonNode look) {
        Integer mask = accessoryMask(look.get("accessories"));
        // Older clients only send the single accessory field.
        int primary = mask != null && !look.has("accessory")
                ? AvatarLook.firstAccessory(mask)
                : option(look, "accessory");
        return new AvatarLook(option(look, "skin"), option(look, "hair"), option(look, "hairColor"),
                option(look, "top"), option(look, "bottom"), option(look, "shoes"), primary, mask,
                readColors(look.get("colors")));
    }

    private static Integer accessoryMask(JsonNode selected) {
        if (selected == null) return null;
        if (!selected.isArray()) throw new IllegalArgumentException("액세서리 선택 목록을 확인해 주세요.");

        int bits = 0;
        for (JsonNode item : selected) {
            if (!item.isInt()) throw new IllegalArgumentException("액세서리 번호를 확인해 주세요.");
            bits |= AvatarLook.accessoryBit(item.intValue());
        }
        return bits;
    }

    private static AvatarColors readColors(JsonNode colors) {
        if (colors == null) return null;
        if (!colors.isObject()) throw new IllegalArgumentException("RGB 색상값을 확인해 주세요.");
        return new AvatarColors(rgb(colors, "skin"), rgb(colors, "hairColor"), rgb(colors, "top"),
                rgb(colors, "bottom"), rgb(colors, "shoes"));
    }

    private static Integer rgb(JsonNode colors, String part) {
        JsonNode value = colors.get(part);
        if (value == null) return null;
        if (!value.isInt()) throw new IllegalArgumentException("RGB 색상값을 확인해 주세요.");
        return value.intValue();
    }

    private static int option(JsonNode data, String key) {
        JsonNode value = data.path(key);
        if (!value.isInt()) throw new IllegalArgumentException("옷장의 항목을 모두 선택해 주세요.");
        return value.intValue();
    }
}
