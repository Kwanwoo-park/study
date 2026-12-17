import {outfitColor, outfits, wornAccessories} from './models.mjs?v=20261217-season';
import {colorEditor, hex} from './color-editor.mjs?v=20261217-season';
import {createPreview} from './scene.mjs?v=20261217-season';

export function wardrobe(send) {
    const dialog = document.getElementById('wardrobe');
    const form = document.getElementById('avatar-form');
    const nameInput = document.getElementById('character-name');
    const fields = document.getElementById('outfit-fields');
    const styleMode = document.getElementById('style-mode');
    const colorMode = document.getElementById('color-mode');
    const styles = document.getElementById('style-panel');
    const colors = document.getElementById('color-panel');
    const accessories = document.getElementById('accessory-options');
    const checkboxes = Array.from(accessories.querySelectorAll('input'));
    const save = document.getElementById('save');
    const status = document.getElementById('save-status');
    const walk = document.getElementById('walk');
    const names = {skin: '피부', hair: '머리 모양', hairColor: '머리 색', top: '상의', bottom: '하의', shoes: '운동화'};
    const controls = new Map();
    let studio, draft, initialName;
    const editor = colorEditor((key, color) => studio?.recolor(key, color));

    function showColors(key) {
        const editing = Boolean(key);
        styleMode.setAttribute('aria-pressed', String(!editing));
        colorMode.setAttribute('aria-pressed', String(editing));
        styles.hidden = editing;
        colors.hidden = colors.disabled = !editing;
        if (editing) {
            editor.edit(draft, key);
        } else {
            for (const part of controls.keys()) syncStyle(part);
        }
    }
    styleMode.addEventListener('click', () => showColors());
    colorMode.addEventListener('click', () => {
        if (colors.hidden) showColors('top');
    });

    function syncStyle(key) {
        const {select, chip, custom} = controls.get(key);
        select.value = String(draft[key]);
        if (!chip) return;
        chip.style.setProperty('--chip', hex(outfitColor(draft, key)));
        custom.hidden = draft.colors[key] == null;
        if (!custom.hidden) {
            const style = outfits[key][draft[key]].split(' ').at(-1);
            custom.text = key === 'top' || key === 'bottom' ? style + ' · 내 색상' : '내 색상';
            select.value = custom.value;
        }
    }
    for (const [key, choices] of Object.entries(outfits)) {
        const row = document.createElement('div');
        const label = document.createElement('label');
        label.textContent = names[key];
        const select = document.createElement('select');
        select.name = key;
        select.id = label.htmlFor = 'style-' + key;
        choices.forEach((name, i) => select.add(new Option(name, String(i))));
        select.addEventListener('change', () => {
            draft[key] = Number(select.value);
            delete draft.colors[key];
            syncStyle(key);
            studio?.wear(draft);
        });
        row.append(label, select);
        let custom, chip;
        if (key !== 'hair') {
            custom = new Option('내 색상', 'custom');
            custom.disabled = true;
            select.add(custom);
            chip = document.createElement('button');
            chip.type = 'button';
            chip.title = (key === 'hairColor' ? '머리' : names[key]) + ' 색상 편집';
            chip.setAttribute('aria-label', chip.title);
            chip.addEventListener('click', () => showColors(key));
            row.append(chip);
        }
        fields.append(row);
        controls.set(key, {select, chip, custom});
    }
    accessories.addEventListener('change', () => {
        draft.accessories = checkboxes.filter(box => box.checked).map(box => Number(box.value));
        studio?.wear(draft);
    });
    const slot = document.getElementById('preset-slot');
    const loadPreset = document.getElementById('preset-load');
    const savePreset = document.getElementById('preset-save');
    let presets = {};
    function updateSlot() {
        loadPreset.disabled = save.disabled || !presets[slot.value];
        savePreset.textContent = presets[slot.value] ? '덮어쓰기' : '보관';
    }
    slot.addEventListener('change', updateSlot);
    savePreset.addEventListener('click', () => {
        status.textContent = send('savePreset', {slot: Number(slot.value), look: draft})
            ? '옷차림 보관 중…' : '잠시 후 다시 시도해 주세요.';
    });
    loadPreset.addEventListener('click', () => {
        const look = presets[slot.value];
        if (!look) return;
        draft = {...look, colors: {...look.colors}, accessories: [...wornAccessories(look)]};
        delete draft.accessory;
        for (const box of checkboxes) box.checked = draft.accessories.includes(Number(box.value));
        showColors();
        studio?.wear(draft);
        status.textContent = '저장하면 이 옷차림이 적용돼요.';
    });
    function busy(value) {
        slot.disabled = savePreset.disabled = value;
        save.disabled = nameInput.disabled = accessories.disabled = value;
        updateSlot();
        styleMode.disabled = colorMode.disabled = value;
        colors.disabled = value || colors.hidden;
        for (const {select, chip} of controls.values()) {
            select.disabled = value;
            if (chip) chip.disabled = value;
        }
    }
    form.addEventListener('submit', event => {
        event.preventDefault();
        if (save.disabled) return;
        const name = nameInput.value.trim().normalize('NFC');
        if ([...name].length > 24) {
            status.textContent = '캐릭터 이름은 24자까지 입력할 수 있어요.';
            nameInput.focus();
            return;
        }
        const changes = {look: draft};
        if (name !== initialName) changes.characterName = name;
        if (!send('wear', changes)) {
            status.textContent = '잠시 후 다시 저장해 주세요.';
            return;
        }
        busy(true);
        status.textContent = '저장 중…';
    });
    walk.addEventListener('click', () => {
        const enabled = walk.getAttribute('aria-pressed') !== 'true';
        walk.setAttribute('aria-pressed', String(enabled));
        studio?.walk(enabled);
    });
    document.getElementById('turn').addEventListener('click', () => studio?.rotate());
    dialog.addEventListener('close', () => studio?.pause());
    return {
        open(player, characterName) {
            if (!player || dialog.open) return;
            draft = {...player.look, colors: {...player.look.colors}, accessories: [...wornAccessories(player.look)]};
            delete draft.accessory;
            for (const box of checkboxes) box.checked = draft.accessories.includes(Number(box.value));
            initialName = characterName ?? '';
            nameInput.value = initialName;
            nameInput.placeholder = initialName ? '기본 이름 사용' : player.name;
            showColors();
            busy(false);
            status.textContent = '';
            dialog.showModal();
            try {
                studio ??= createPreview(document.getElementById('preview'));
                studio.wear(draft);
            } catch {
                status.textContent = '이 기기에서는 3D 미리보기를 열 수 없어요.';
            }
        },
        progress(data, saved) {
            presets = data.presets;
            checkboxes.find(box => box.value === '4').disabled = data.level < 2;
            const crown = checkboxes.find(box => box.value === '5');
            if (crown) crown.disabled = !data.crown;
            updateSlot();
            if (saved) status.textContent = '옷차림을 보관했어요.';
        },
        saved() { busy(false); dialog.close(); },
        error(text) { busy(false); status.textContent = text; }
    };
}
