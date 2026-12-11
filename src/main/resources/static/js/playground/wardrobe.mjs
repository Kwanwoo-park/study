import {outfits, wornAccessories} from './models.mjs?v=20261211-accessories';
import {createPreview} from './scene.mjs?v=20261211-accessories';

export function wardrobe(send) {
    const dialog = document.getElementById('wardrobe');
    const form = document.getElementById('avatar-form');
    const nameInput = document.getElementById('character-name');
    const fields = document.getElementById('outfit-fields');
    const accessories = document.getElementById('accessory-options');
    const checkboxes = Array.from(accessories.querySelectorAll('input'));
    const save = document.getElementById('save');
    const status = document.getElementById('save-status');
    const walk = document.getElementById('walk');
    const names = {skin: '피부', hair: '머리 모양', hairColor: '머리 색', top: '상의', bottom: '하의', shoes: '운동화'};
    const controls = new Map();
    let studio, draft, initialName;
    for (const [key, choices] of Object.entries(outfits)) {
        const label = document.createElement('label');
        label.textContent = names[key];
        const select = document.createElement('select');
        select.name = key;
        choices.forEach((name, i) => select.add(new Option(name, String(i))));
        select.addEventListener('change', () => {
            draft[key] = Number(select.value);
            studio?.wear(draft);
        });
        label.append(select);
        fields.append(label);
        controls.set(key, select);
    }
    accessories.addEventListener('change', () => {
        draft.accessories = checkboxes.filter(box => box.checked).map(box => Number(box.value));
        studio?.wear(draft);
    });
    function busy(value) {
        save.disabled = nameInput.disabled = accessories.disabled = value;
        for (const control of controls.values()) control.disabled = value;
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
            draft = {...player.look, accessories: [...wornAccessories(player.look)]};
            delete draft.accessory;
            for (const box of checkboxes) box.checked = draft.accessories.includes(Number(box.value));
            initialName = characterName ?? '';
            nameInput.value = initialName;
            nameInput.placeholder = initialName ? '기본 이름 사용' : player.name;
            for (const [key, select] of controls) select.value = String(draft[key]);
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
        saved() { busy(false); dialog.close(); },
        error(text) { busy(false); status.textContent = text; }
    };
}
