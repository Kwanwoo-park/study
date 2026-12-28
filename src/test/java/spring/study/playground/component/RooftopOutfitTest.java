package spring.study.playground.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import spring.study.playground.entity.AvatarLook;

import static org.assertj.core.api.Assertions.*;

class RooftopOutfitTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void newAndLegacyOutfitsExposeListAndFirstItem() {
        ObjectNode look = clothing();
        look.put("accessory", 3);
        assertThat(OutfitReader.read(look).accessories()).containsExactly(3);
        look.remove("accessory");
        look.putArray("accessories").add(3).add(1).add(3);
        AvatarLook outfit = OutfitReader.read(look);
        assertThat(outfit.accessories()).containsExactly(1, 3);
        JsonNode json = mapper.valueToTree(outfit);
        assertThat(json.path("accessory").intValue()).isEqualTo(1);
        assertThat(json.path("accessories").toString()).isEqualTo("[1,3]");
        assertThat(json.has("accessoryMask")).isFalse();
        look.putArray("accessories");
        assertThat(OutfitReader.read(look).accessories()).isEmpty();
    }

    @Test
    void rgbOverridesRoundTripThroughTheSocketWithoutLosingBlackOrDefaults() throws Exception {
        ObjectNode look = clothing().put("accessory", 0);
        assertThat(OutfitReader.read(look).colors()).isNull();
        ObjectNode colors = look.putObject("colors");
        colors.put("hairColor", 0).put("top", 0xffffff).put("shoes", 0x0011ff);
        AvatarLook outfit = OutfitReader.read(look);
        assertThat(outfit.colors().skin()).isNull();
        assertThat(outfit.colors().hairColor()).isZero();
        assertThat(mapper.valueToTree(outfit).get("colors")).isEqualTo(colors);
        for (String invalid : new String[]{"null", "[]", "1", "{\"top\":-1}", "{\"bottom\":16777216}",
                "{\"skin\":3.2}", "{\"shoes\":\"0\"}", "{\"hairColor\":4294967296}"}) {
            look.set("colors", mapper.readTree(invalid));
            assertThatThrownBy(() -> OutfitReader.read(look)).as(invalid).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsUnknownItemsAndMalformedSelections() throws Exception {
        ObjectNode look = clothing();
        assertThatThrownBy(() -> OutfitReader.read(look)).isInstanceOf(IllegalArgumentException.class);
        for (String invalid : new String[]{"null", "1", "{}", "[0]", "[-1]", "[6]", "[1.5]", "[\"2\"]", "[null]"}) {
            look.set("accessories", mapper.readTree(invalid));
            assertThatThrownBy(() -> OutfitReader.read(look)).as(invalid).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private ObjectNode clothing() {
        return mapper.createObjectNode().put("skin", 1).put("hair", 0).put("hairColor", 0)
                .put("top", 0).put("bottom", 0).put("shoes", 0);
    }
}
