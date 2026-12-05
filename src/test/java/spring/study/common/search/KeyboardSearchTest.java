package spring.study.common.search;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class KeyboardSearchTest {
    @ParameterizedTest
    @CsvSource({"ㅅㄷㄴㅅ, test", "안녕, dkssud", "한글, gksrmf", "까, Rk", "괜찮아, rhoscksgdk",
            "읽어, dlfrdj", "달가, ekfrk", "안녕 123!, dkssud 123!"})
    void convertsTwoSetKeystrokesInBothDirections(String korean, String english) {
        assertThat(KeyboardSearch.toEnglish(korean)).isEqualTo(english);
        assertThat(KeyboardSearch.toKorean(english)).isEqualTo(korean);
    }

    @Test
    void keepsOriginalAndMixedScriptQueriesWithLiteralSqlWildcards() {
        var patterns = KeyboardSearch.containsPatterns("안녕 test%_!");

        assertThat(patterns.original()).isEqualTo("%안녕 test!%!_!!%");
        assertThat(patterns.english()).isEqualTo("%dkssud test!%!_!!%");
        assertThat(patterns.korean()).isEqualTo("%안녕 ㅅㄷㄴㅅ!%!_!!%");
        assertThat(KeyboardSearch.toEnglish("안녕 café")).isEqualTo("dkssud café");
    }
}
