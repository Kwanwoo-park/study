(() => {
    // Templates have a single root. Clone the contents, never the template element itself.
    function clone(id) {
        const root = document.getElementById(id)?.content?.firstElementChild;
        if (!root) throw new Error('화면 템플릿을 찾을 수 없습니다. ' + id);
        return root.cloneNode(true);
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

    // Scrolling cannot load the next page if the current rows fit inside the viewport.
    function pageControl(list, label, load) {
        const button = el('button', {type: 'button', class: 'btn btn-sm btn-outline-secondary', onclick: () => load()});
        const row = el(list.tagName === 'UL' ? 'li' : 'div', {class: 'page-more text-center py-2'}, button);
        return {
            pending() {
                button.disabled = true;
                button.textContent = '불러오는 중…';
            },
            remove() { row.remove(); },
            show(failed = false) {
                button.disabled = false;
                button.textContent = label + (failed ? ' 다시 불러오기' : ' 더 보기');
                if (!row.parentElement) list.append(row);
            },
        };
    }

    function debounce(action, delay = 250) {
        let timer;
        const cancel = () => clearTimeout(timer);
        function schedule(...args) {
            cancel();
            timer = setTimeout(() => action(...args), delay);
        }
        return {schedule, cancel};
    }

    function bindListSearch({form, input, clear, search, showClear}) {
        const pending = debounce(run);
        function run(force = false) {
            pending.cancel();
            showClear(Boolean(input.value));
            search(input.value.trim(), force);
        }
        function change(event) {
            showClear(Boolean(input.value));
            if (event.isComposing) pending.cancel();
            else pending.schedule();
        }
        input.addEventListener('input', change);
        input.addEventListener('compositionend', change);
        form.addEventListener('submit', event => {
            event.preventDefault();
            run(true);
        });
        clear.addEventListener('click', () => {
            input.value = '';
            run();
            input.focus();
        });
        return run;
    }

    const amountFormat = new Intl.NumberFormat('ko-KR');
    const won = value => amountFormat.format(Number(value)) + '원';
    // Server local date-times are already in Korea time. Keep the date and minute as received.
    const stamp = value => value?.slice(0, 16).replace('T', ' ') || '';
    const todayKorea = () => new Date(Date.now() + 9 * 3600000).toISOString().slice(0, 10);

    const isVideoSource = src => /\.(mp4|mov)(?:[?#]|$)/i.test(src);

    // Lists can show dozens of attachments. Do not fetch the video just to draw a tile.
    function mediaThumbnail(src) {
        return isVideoSource(src) ? {src: '/img/board-video.svg', alt: '동영상'} : {src, alt: ''};
    }

    function videoPlayer(label, preload = 'none') {
        const video = el('video', {'aria-label': label});
        video.controls = true;
        video.playsInline = true;
        video.preload = preload;
        return video;
    }

    function releaseVideo(video) {
        if (!video) return;
        video.pause();
        video.removeAttribute('src');
        video.load();
    }

    globalThis.StudyUI = Object.freeze({clone, el, pageControl, debounce, bindListSearch, won, stamp, todayKorea,
        isVideoSource, mediaThumbnail, videoPlayer, releaseVideo});
})();
