(function (global) {
    'use strict';

    const keys = 'qwertyuiopasdfghjklzxcvbnmQWERTOP';
    const jamo = 'ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡㅃㅉㄸㄲㅆㅒㅖ';
    const initials = 'ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ';
    const vowels = 'ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ';
    const finals = '\0ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ';
    const compounds = {
        'ㅘ': 'hk', 'ㅙ': 'ho', 'ㅚ': 'hl', 'ㅝ': 'nj', 'ㅞ': 'np', 'ㅟ': 'nl', 'ㅢ': 'ml',
        'ㄳ': 'rt', 'ㄵ': 'sw', 'ㄶ': 'sg', 'ㄺ': 'fr', 'ㄻ': 'fa', 'ㄼ': 'fq', 'ㄽ': 'ft',
        'ㄾ': 'fx', 'ㄿ': 'fv', 'ㅀ': 'fg', 'ㅄ': 'qt'
    };

    function toKeys(text) {
        return Array.from(text.normalize('NFD'), letter => {
            const code = letter.codePointAt(0);
            const compatible = initials[code - 0x1100] || vowels[code - 0x1161] || finals[code - 0x11a7] || letter;
            return compounds[compatible] || keys[jamo.indexOf(compatible)] || compatible;
        }).join('').normalize('NFC');
    }

    function preserveShiftKeys(text) {
        return text.replace(/[A-Z]/g, key => 'QWERTOP'.includes(key) ? key : key.toLowerCase());
    }

    function matcher(query) {
        const original = query.toLowerCase();
        const converted = toKeys(query).toLowerCase();
        const keyQuery = preserveShiftKeys(query);

        return value => {
            const text = value.toLowerCase();
            if (text.includes(original) || text.includes(converted)) return true;
            const valueKeys = toKeys(value);
            return valueKeys !== value && preserveShiftKeys(valueKeys).includes(keyQuery);
        };
    }

    global.KeyboardSearch = {matcher};
})(window);
