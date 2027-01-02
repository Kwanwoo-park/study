package spring.study.chat.preview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.text.Normalizer;

import static org.assertj.core.api.Assertions.assertThat;

class MessageLinkTest {
    @Test
    void convertsOnlyTheInternationalHostAndKeepsTheOriginalPathAndQuery() {
        String path = Normalizer.normalize("/문서/서울_(도시)?q=여행%20사진", Normalizer.Form.NFD);
        String text = "자료 (www.한글.한국" + path + "#목차). https://second.example.org";

        assertThat(MessageLink.first(text))
                .contains(URI.create("https://www.xn--bj0bj06e.xn--3e0b707e" + path));
    }

    @Test
    void recognisesTheSameWhitespaceAndBalancedParenthesesAsTheBrowser() {
        assertThat(MessageLink.first("안내\ufeffhttps://example.org/wiki/서울_(도시))."))
                .contains(URI.create("https://example.org/wiki/서울_(도시)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://faß.de/story", "https://user@example.org",
            "https://example.org/book[2]", "https://example.org:99999/news"})
    void neverFetchesAnotherLinkWhenTheFirstDestinationIsAmbiguousOrInvalid(String first) {
        assertThat(MessageLink.first(first + " https://second.example.org")).isEmpty();
    }
}
