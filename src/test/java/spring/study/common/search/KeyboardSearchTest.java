package spring.study.common.search;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KeyboardSearchTest {
    @Test
    void convertsTwoSetKeystrokesInBothDirections() {
        String korean = "ㅅㄷㄴㅅ 까 괜찮아 달가 123!";
        String english = "test Rk rhoscksgdk ekfrk 123!";
        assertThat(KeyboardSearch.toEnglish(korean)).isEqualTo(english);
        assertThat(KeyboardSearch.toKorean(english)).isEqualTo(korean);
    }

    @Test
    void mixedScriptSearchKeepsTextAndLiteralWildcards() {
        KeyboardSearch.LikePatterns patterns = KeyboardSearch.containsPatterns("안녕 test%_!");

        assertThat(patterns.original()).isEqualTo("%안녕 test!%!_!!%");
        assertThat(patterns.english()).isEqualTo("%dkssud test!%!_!!%");
        assertThat(patterns.korean()).isEqualTo("%안녕 ㅅㄷㄴㅅ!%!_!!%");
        assertThat(KeyboardSearch.toEnglish("안녕 café")).isEqualTo("dkssud café");
    }
}
