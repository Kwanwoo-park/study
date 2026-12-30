(() => {
    'use strict';

    function linkAddress(value, image) {
        const address = value.trim();
        if (!/^https?:\/\/[^/?#\s\\][^\s\\]*$/i.test(address)) return null;
        try {
            const parsed = new URL(address);
            if (parsed.username || parsed.password || (image && parsed.protocol !== 'https:')) return null;
            return address.replace(/^https?:/i, parsed.protocol);
        } catch {
            return null;
        }
    }

    function edit(image, label, url, commit) {
        const {button, caption, dialog, el, field, row} = window.Study;
        const kind = image ? '이미지' : '링크';
        const address = field(kind + ' 주소', {type:'url', value:url, placeholder:'https://', spellcheck:'false'});
        const name = field(image ? '사진 설명' : '링크 이름', {value:label, placeholder:'선택 사항'});
        const apply = button(url ? '수정' : '추가', () => {
            const href = linkAddress(address.value, image);
            if (!href) {
                address.focus();
                throw Error(image ? 'https://로 시작하는 이미지 주소를 입력해 주세요.' : 'http:// 또는 https://로 시작하는 주소를 입력해 주세요.');
            }
            if (name.value.includes(']')) {
                name.focus();
                throw Error('이름과 설명에는 닫는 대괄호(])를 쓸 수 없어요.');
            }
            if (commit((image ? '!' : '') + '[' + name.value.trim() + '](' + href + ')')) editor.close();
        }, 'primary');
        const editor = dialog(kind + (url ? ' 수정' : ' 추가'),
            el('label', {class:'studio-row'}, kind + ' 주소', address),
            el('label', {class:'studio-row'}, image ? '사진 설명' : '링크 이름', name),
            image && caption('메모에서 사진 링크를 누르면 이미지를 불러와요.'), row(apply));
        for (const input of [address, name]) {
            input.addEventListener('keydown', event => {
                if (event.key !== 'Enter' || event.isComposing || event.keyCode === 229) return;
                event.preventDefault();
                apply.click();
            });
        }
        address.focus();
    }

    window.MemoBlockLink = {edit};
})();
