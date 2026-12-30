export function bindRoomTitles(get, api, onSaved) {
    const editor = get('names');
    const common = get('common-name');
    const status = get('name-status');
    const buttons = [get('alias-save'), get('title-save')];

    function field(key, label) {
        const form = get(key + '-form');
        const input = get(key + '-input');
        form.addEventListener('submit', async event => {
            event.preventDefault();
            if (buttons.some(button => button.disabled) || editor.hidden || form.hidden) return;
            status.classList.toggle('error', false);
            status.textContent = '저장하고 있어요.';
            for (const button of buttons) button.disabled = true;
            input.disabled = true;
            try {
                const details = await api.tool('/' + key, 'PUT', {name: input.value.trim()});
                onSaved(details, key);
                status.textContent = label + ' 설정을 저장했어요.';
            } catch (error) {
                status.textContent = error instanceof TypeError ? '저장하지 못했어요. 다시 시도해 주세요.' : error.message;
                status.classList.toggle('error', true);
            } finally {
                for (const button of buttons) button.disabled = false;
                input.disabled = false;
            }
        });

        return (value, visible, saved) => {
            form.hidden = !visible;
            // A membership change or a save in the other field must not discard a draft.
            if (!visible || key === saved || input.value === input.defaultValue) {
                input.value = value;
            }
            input.defaultValue = value;
        };
    }

    const alias = field('alias', '별명');
    const title = field('title', '공통 제목');
    return {
        render(data, saved) {
            const canRename = !data.direct && Boolean(data.canRename);
            alias(data.alias || '', true, saved);
            title(data.groupName || '', canRename, saved);
            common.hidden = canRename || !data.groupName || !data.alias;
            common.textContent = common.hidden ? '' : '공통 제목 · ' + data.groupName;
            editor.hidden = false;
        },
        clear() {
            editor.open = false;
            editor.hidden = true;
            alias('', false);
            title('', false);
            common.textContent = status.textContent = '';
        }
    };
}
