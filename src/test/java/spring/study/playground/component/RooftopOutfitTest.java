package spring.study.playground.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class RooftopOutfitTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsNewAndLegacySelectionsAndExposesTheListAndFirstItem() {
        var look = clothing();
        look.put("accessory", 3);
        assertThat(RooftopSocket.readLook(look).accessories()).containsExactly(3);
        look.remove("accessory");
        look.putArray("accessories").add(3).add(1).add(3);
        var outfit = RooftopSocket.readLook(look);
        assertThat(outfit.accessories()).containsExactly(1, 3);
        var json = mapper.valueToTree(outfit);
        assertThat(json.path("accessory").intValue()).isEqualTo(1);
        assertThat(json.path("accessories").toString()).isEqualTo("[1,3]");
        assertThat(json.has("accessoryMask")).isFalse();
        look.putArray("accessories");
        assertThat(RooftopSocket.readLook(look).accessories()).isEmpty();
    }

    @Test
    void rejectsUnknownItemsAndMalformedSelections() throws Exception {
        var look = clothing();
        assertThatThrownBy(() -> RooftopSocket.readLook(look)).isInstanceOf(IllegalArgumentException.class);
        for (String invalid : new String[]{"null", "1", "{}", "[0]", "[-1]", "[4]", "[1.5]", "[\"2\"]", "[null]"}) {
            look.set("accessories", mapper.readTree(invalid));
            assertThatThrownBy(() -> RooftopSocket.readLook(look)).as(invalid).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private ObjectNode clothing() {
        return mapper.createObjectNode().put("skin", 1).put("hair", 0).put("hairColor", 0)
                .put("top", 0).put("bottom", 0).put("shoes", 0);
    }
}
