(() => {
    const base = '/api/studio';
    let token;
    async function api(path, method = 'GET', body, keepalive = false) {
        const headers = {};
        if (method !== 'GET') {
            token ??= api('/token').then(r => r.token).catch(e => { token = null; throw e; });
            headers['X-XSRF-TOKEN'] = await token;
        }
        if (body != null && !(body instanceof FormData)) {
            headers['Content-Type'] = 'application/json';
            body = JSON.stringify(body);
        }
        const result = await fetch(base + path, {method, headers, body, keepalive, cache:'no-store'});
        const data = await result.text();
        let value;
        try { value = data && JSON.parse(data); } catch { value = null; }
        if (!result.ok) {
            if (result.status === 403) token = null;
            throw Object.assign(new Error(value?.message || (result.status === 401 ? '로그인이 필요해요.' : '요청을 처리할 수 없어요. 잠시 후 다시 시도해 주세요.')), {status:result.status});
        }
        return value;
    }
    function el(tag, attrs = {}, ...children) {
        const node = document.createElement(tag);
        for (const [key, value] of Object.entries(attrs)) {
            if (value == null || value === false) continue;
            if (key === 'class') node.className = value;
            else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
            else node.setAttribute(key, value === true ? '' : value);
        }
        node.append(...children.flat().filter(c => c != null && c !== false));
        return node;
    }
    function table(labels, rows) {
        const columns = labels.map(label => el('th', {scope:'col'}, label));
        const content = rows.map(values => el('tr', {}, values.map((value, index) =>
            el('td', {'data-label':labels[index]}, value))));
        const layout = labels.length >= 6 ? 'ops-wide' : labels.length >= 4 ? 'ops-medium' : 'ops-compact';
        return el('div', {class:'ops-table-wrap', style:'overflow:auto'}, el('table', {class:'ops-table ' + layout},
            el('thead', {}, el('tr', {}, columns)), el('tbody', {}, content)));
    }
    function notify(message) {
        const toast = el('div', {class:'studio-toast', role:'status'}, message?.message || String(message));
        (document.querySelector('dialog[open]:last-of-type') || document.body).append(toast);
        setTimeout(() => toast.remove(), 3400);
    }
    function button(text, action, style = '') {
        const b = el('button', {type:'button', class:'studio-btn ' + style}, text);
        b.onclick = async event => {
            event.preventDefault();
            b.disabled = true;
            try { await action(b); } catch (error) { notify(error); }
            finally { b.disabled = false; }
        };
        return b;
    }
    const row = (...children) => el('div',{class:'studio-row'},...children);
    const panel = (...children) => el('section',{class:'studio-panel'},...children);
    const caption = value => el('small',{class:'studio-caption'},value);
    const field = (placeholder, options={}) => el('input',{placeholder,'aria-label':placeholder,...options});
    function select(title, options, current) {
        return el('select',{'aria-label':title}, options.map(([value, label]) =>
            el('option',{value, selected: String(current) === String(value)}, label)));
    }
    function dialog(title, ...children) {
        const d = el('dialog',{class:'studio studio-dialog', 'aria-label':title});
        d.append(row(el('h2',{},title),button('닫기', () => { if (!d.guard || d.guard()) d.close(); })), ...children.filter(node => node != null && node !== false));
        d.addEventListener('cancel', e => { if (d.guard && !d.guard()) e.preventDefault(); });
        d.addEventListener('close', () => d.remove(), {once:true});
        document.body.append(d);
        d.showModal();
        return d;
    }
    function clock(n) {
        const seconds = Math.max(0,Math.floor(n) || 0);
        const minutes = Math.floor(seconds/60);
        const pad = v => String(v).padStart(2,'0');
        return (minutes >= 60 ? Math.floor(minutes/60)+':'+pad(minutes%60) : minutes) + ':' + pad(seconds%60);
    }
    window.Study = {api,el,table,row,panel,button,caption,field,select,dialog,notify,clock};
})();
