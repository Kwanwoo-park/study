package spring.study.common.search;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class KeyboardSearch {
    private static final String KEYS = "qwertyuiopasdfghjklzxcvbnmQWERTOP";
    private static final String JAMO = "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡㅃㅉㄸㄲㅆㅒㅖ";
    private static final String INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String FINALS = "\0ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    private static final int SYLLABLE_BASE = 0xAC00;
    private static final Pattern ENGLISH_RUN = Pattern.compile("[a-zA-Z]+");

    private static final Map<Character, String> COMPOUND_VOWELS = Map.of(
            'ㅘ', "ㅗㅏ", 'ㅙ', "ㅗㅐ", 'ㅚ', "ㅗㅣ", 'ㅝ', "ㅜㅓ", 'ㅞ', "ㅜㅔ", 'ㅟ', "ㅜㅣ", 'ㅢ', "ㅡㅣ");
    private static final Map<Character, String> COMPOUND_FINALS = Map.ofEntries(
            Map.entry('ㄳ', "ㄱㅅ"), Map.entry('ㄵ', "ㄴㅈ"), Map.entry('ㄶ', "ㄴㅎ"), Map.entry('ㄺ', "ㄹㄱ"),
            Map.entry('ㄻ', "ㄹㅁ"), Map.entry('ㄼ', "ㄹㅂ"), Map.entry('ㄽ', "ㄹㅅ"), Map.entry('ㄾ', "ㄹㅌ"),
            Map.entry('ㄿ', "ㄹㅍ"), Map.entry('ㅀ', "ㄹㅎ"), Map.entry('ㅄ', "ㅂㅅ"));

    private KeyboardSearch() {
    }

    public static LikePatterns containsPatterns(String keyword) {
        String english = toEnglish(keyword);
        String korean = toKorean(keyword);
        return new LikePatterns(likePattern(keyword), likePattern(english), likePattern(korean));
    }

    public record LikePatterns(String original, String english, String korean) {
    }

    private static String likePattern(String value) {
        return "%" + value.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    static String toEnglish(String value) {
        StringBuilder keys = new StringBuilder();
        for (char letter : Normalizer.normalize(value, Normalizer.Form.NFD).toCharArray()) {
            char jamo = compatibilityJamo(letter);
            String parts = COMPOUND_VOWELS.get(jamo);
            if (parts == null) parts = COMPOUND_FINALS.get(jamo);
            if (parts == null) {
                keys.append(keyFor(jamo));
            } else {
                keys.append(keyFor(parts.charAt(0))).append(keyFor(parts.charAt(1)));
            }
        }
        // Recompose non-Hangul characters that were decomposed while reading the jamo.
        return Normalizer.normalize(keys, Normalizer.Form.NFC);
    }

    private static char compatibilityJamo(char letter) {
        if (letter >= 0x1100 && letter < 0x1100 + INITIALS.length()) return INITIALS.charAt(letter - 0x1100);
        if (letter >= 0x1161 && letter < 0x1161 + VOWELS.length()) return VOWELS.charAt(letter - 0x1161);
        if (letter > 0x11A7 && letter < 0x11A7 + FINALS.length()) return FINALS.charAt(letter - 0x11A7);
        return letter;
    }

    private static char keyFor(char jamo) {
        int index = JAMO.indexOf(jamo);
        return index < 0 ? jamo : KEYS.charAt(index);
    }

    static String toKorean(String value) {
        return ENGLISH_RUN.matcher(value).replaceAll(run -> compose(run.group()));
    }

    private static String compose(String keys) {
        StringBuilder text = new StringBuilder();
        for (int start = 0; start < keys.length();) {
            char initial = jamoAt(keys, start);
            char vowel = jamoAt(keys, start + 1);
            if (INITIALS.indexOf(initial) < 0 || VOWELS.indexOf(vowel) < 0) {
                char compound = combine(COMPOUND_VOWELS, initial, vowel);
                text.append(compound == 0 ? initial : compound);
                start += compound == 0 ? 1 : 2;
                continue;
            }

            int end = start + 2;
            char compoundVowel = combine(COMPOUND_VOWELS, vowel, jamoAt(keys, end));
            if (compoundVowel != 0) {
                vowel = compoundVowel;
                end++;
            }

            char finalJamo = jamoAt(keys, end);
            if (FINALS.indexOf(finalJamo) > 0 && VOWELS.indexOf(jamoAt(keys, end + 1)) < 0) {
                end++;
                char compoundFinal = combine(COMPOUND_FINALS, finalJamo, jamoAt(keys, end));
                if (compoundFinal != 0 && VOWELS.indexOf(jamoAt(keys, end + 1)) < 0) {
                    finalJamo = compoundFinal;
                    end++;
                }
            } else {
                finalJamo = 0;
            }

            text.append((char) (SYLLABLE_BASE + (INITIALS.indexOf(initial) * VOWELS.length() + VOWELS.indexOf(vowel))
                    * FINALS.length() + FINALS.indexOf(finalJamo)));
            start = end;
        }
        return text.toString();
    }

    private static char jamoAt(String keys, int index) {
        if (index >= keys.length()) return 0;
        char key = keys.charAt(index);
        int mapped = KEYS.indexOf(key);
        if (mapped < 0) mapped = KEYS.indexOf(Character.toLowerCase(key));
        return JAMO.charAt(mapped);
    }

    private static char combine(Map<Character, String> compounds, char first, char second) {
        for (Map.Entry<Character, String> entry : compounds.entrySet()) {
            String pair = entry.getValue();
            if (pair.charAt(0) == first && pair.charAt(1) == second) return entry.getKey();
        }
        return 0;
    }
}
