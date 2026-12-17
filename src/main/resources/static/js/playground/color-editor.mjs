import {outfitColor} from './models.mjs?v=20261217-season';

const palette = [
    [0xffb4b0, '살구 분홍'], [0xffd19b, '살구'], [0xffed98, '레몬'], [0xb9e898, '연두'],
    [0x98e5d3, '민트'], [0xa8d6ff, '하늘'], [0xd3bcff, '라일락'], [0xffffff, '흰색'],
    [0xef5350, '빨강'], [0xff9138, '주황'], [0xf6c831, '노랑'], [0x58b85c, '초록'],
    [0x14b8a6, '청록'], [0x3685ed, '파랑'], [0x9359ee, '보라'], [0x969ba5, '회색'],
    [0x922449, '와인'], [0x925337, '밤색'], [0xbb8320, '황토'], [0x275536, '진초록'],
    [0x115b66, '진청록'], [0x233e77, '남색'], [0x593888, '진보라'], [0x000000, '검정']
];

export function hex(color) {
    return '#' + color.toString(16).padStart(6, '0');
}

export function rgb(red, green, blue) {
    if (![red, green, blue].every(n => Number.isInteger(n) && n >= 0 && n <= 255)) return null;
    return (red << 16) | (green << 8) | blue;
}

export function colorEditor(onChange) {
    const panel = document.getElementById('color-panel');
    const parts = panel.querySelectorAll('[data-part]');
    const grid = document.getElementById('color-palette');
    const picker = document.getElementById('color-picker');
    const code = document.getElementById('color-hex');
    const channels = Array.from(document.querySelectorAll('#rgb-fields input'));
    const hint = document.getElementById('rgb-hint');
    const help = hint.textContent;
    const reset = document.getElementById('color-reset');
    let draft, active;

    function render(syncInputs = true) {
        const color = outfitColor(draft, active);
        const value = hex(color);
        for (const button of parts) {
            const key = button.dataset.part;
            button.style.setProperty('--chip', hex(outfitColor(draft, key)));
            button.setAttribute('aria-pressed', String(active === key));
        }
        for (const swatch of grid.children) {
            swatch.setAttribute('aria-pressed', String(swatch.value === value));
        }
        reset.disabled = draft.colors[active] == null;
        if (picker.value !== value) picker.value = value;
        code.textContent = value.toUpperCase();
        code.style.setProperty('--chip', value);
        if (syncInputs) {
            const values = [color >> 16, (color >> 8) & 255, color & 255];
            channels.forEach((input, i) => { input.value = String(values[i]); });
        }
        hint.textContent = help;
        hint.classList.remove('invalid');
    }

    function choose(color, syncInputs = true) {
        delete draft.colors[active];
        if (color != null && color !== outfitColor(draft, active)) draft.colors[active] = color;
        render(syncInputs);
        onChange(active, outfitColor(draft, active));
    }

    for (const button of parts) {
        button.addEventListener('click', () => {
            active = button.dataset.part;
            render();
        });
    }
    for (const [color, name] of palette) {
        const swatch = document.createElement('button');
        swatch.type = 'button';
        swatch.value = hex(color);
        swatch.style.backgroundColor = swatch.value;
        swatch.title = name + ' ' + swatch.value.toUpperCase();
        swatch.setAttribute('aria-label', swatch.title);
        swatch.addEventListener('click', () => choose(color));
        grid.append(swatch);
    }
    picker.addEventListener('input', () => choose(parseInt(picker.value.slice(1), 16)));
    reset.addEventListener('click', () => choose(null));
    for (const input of channels) {
        input.addEventListener('input', () => {
            const color = rgb(...channels.map(field => field.valueAsNumber));
            if (color === null) {
                hint.textContent = 'R, G, B에 각각 0~255 사이의 정수를 입력해 주세요.';
                hint.classList.add('invalid');
                return;
            }
            choose(color, false);
        });
    }

    return {
        edit(look, key = 'top') {
            draft = look;
            active = key;
            render();
        }
    };
}
