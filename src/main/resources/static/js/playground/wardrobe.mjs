import {outfits} from './models.mjs';
import {createPreview} from './scene.mjs';

export function wardrobe(send) {
    const dialog = document.getElementById('wardrobe');
    const fields = document.getElementById('outfit-fields');
    const save = document.getElementById('save');
    const status = document.getElementById('save-status');
    const walk = document.getElementById('walk');
    const names = {skin: '피부', hair: '머리 모양', hairColor: '머리 색', top: '상의', bottom: '하의', shoes: '운동화', accessory: '액세서리'};
    const controls = new Map();
    let studio, draft;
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
    function busy(value) {
        save.disabled = value;
        for (const control of controls.values()) control.disabled = value;
    }
    save.addEventListener('click', () => {
        if (send('wear', {look: draft})) { busy(true); status.textContent = '저장 중…'; }
    });
    walk.addEventListener('click', () => {
        const enabled = walk.getAttribute('aria-pressed') !== 'true';
        walk.setAttribute('aria-pressed', String(enabled));
        studio?.walk(enabled);
    });
    document.getElementById('turn').addEventListener('click', () => studio?.rotate());
    dialog.addEventListener('close', () => studio?.pause());
    return {
        open(look) {
            if (!look || dialog.open) return;
            draft = {...look};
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
