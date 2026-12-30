(function () {
    function draftValue(field) {
        return field.type === 'checkbox' && !field.checked ? field.dataset.offValue : field.value;
    }

    function bind(form) {
        if (!form?.dataset.draftKey) return;
        const key = 'study:text-draft:' + form.dataset.draftKey;
        const fields = [...form.querySelectorAll('[data-draft-field]')];
        const initial = Object.fromEntries(fields.map(field => [field.id, draftValue(field)]));
        const optIn = form.querySelector('[data-draft-opt-in]');
        const clearButton = form.querySelector('[data-draft-clear]');
        const status = form.querySelector('[data-draft-status]');
        let timer;

        function clear() {
            window.clearTimeout(timer);
            timer = undefined;
            try {
                localStorage.removeItem(key);
                clearButton.hidden = true;
                status.textContent = '';
            } catch (error) {
                status.textContent = '이 브라우저에서 임시저장에 접근할 수 없습니다.';
            }
        }

        function save() {
            timer = undefined;
            if (optIn && !optIn.checked) return;
            const values = Object.fromEntries(fields.map(field => [field.id, draftValue(field)]));
            if (fields.every(field => values[field.id] === initial[field.id])) {
                clear();
                return;
            }
            try {
                localStorage.setItem(key, JSON.stringify(values));
                clearButton.hidden = false;
                status.textContent = '이 브라우저에 임시저장했어요. 첨부 파일은 저장되지 않아요.';
            } catch (error) {
                status.textContent = '이 브라우저에 임시저장하지 못했어요.';
            }
        }

        function scheduleSave() {
            if (optIn && !optIn.checked) return;
            window.clearTimeout(timer);
            timer = window.setTimeout(save, 250);
        }

        function flush() {
            if (timer === undefined) return;
            window.clearTimeout(timer);
            save();
        }

        function hasUnsavedChanges() {
            if (fields.every(field => draftValue(field) === initial[field.id])) return false;
            if (optIn && !optIn.checked) return true;
            flush();
            try {
                const saved = JSON.parse(localStorage.getItem(key));
                return fields.some(field => saved?.[field.id] !== draftValue(field));
            } catch {
                return true;
            }
        }

        try {
            const saved = JSON.parse(localStorage.getItem(key));
            if (saved) {
                fields.forEach(field => {
                    const value = saved[field.id];
                    if (typeof value !== 'string') return;
                    if (field.type === 'checkbox') field.checked = value === field.value;
                    else field.value = value;
                });
                if (optIn) optIn.checked = true;
                clearButton.hidden = false;
                status.textContent = '임시저장한 글을 불러왔어요. 첨부 파일은 다시 선택해 주세요.';
            }
        } catch (error) {
            status.textContent = '임시저장한 글을 불러오지 못했어요.';
        }

        fields.forEach(field => field.addEventListener('input', scheduleSave));
        optIn?.addEventListener('change', () => {
            if (optIn.checked) save();
            else clear();
        });
        clearButton.addEventListener('click', clear);
        window.addEventListener('pagehide', flush);
        return {clear, hasUnsavedChanges};
    }

    window.TextDraft = {bind};
})();
