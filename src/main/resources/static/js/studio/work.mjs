import {createRouter} from '../core/router.mjs';
import {createOrganizer} from './organizer.mjs';
import {createProjects} from './projects.mjs';
import {createTemplateStore} from './template-store.mjs';
import {createSchedule} from './schedule.mjs';
import {createShelf} from './shelf.mjs';
import {createNotes} from './shared-notes.mjs';
import {createRooms} from './rooms.mjs';

export function startWorkspace(env) {
    const {Study, StudyActivity, document, location} = env;
    const {el, row, panel, button, caption} = Study;
    const root = document.querySelector('#workspace');
    const title = value => el('h2', {}, value);
    const label = value => el('span', {class: 'studio-grow'}, value);
    const link = (text, href) => el('a', {href, class: 'studio-btn'}, text);
    const item = (...nodes) => el('div', {class: 'studio-item'}, row(...nodes));
    const empty = text => panel(caption(text));
    const current = env.StudyUI.todayKorea();
    const params = new URLSearchParams(location.search);
    const openReview = params.get('review') === '1';
    function workspaceLink(tab, code, extra = {}) {
        const query = new URLSearchParams();
        if (code) query.set('room', code);
        if (params.has('embedded')) query.set('embedded', '1');
        for (const [name, value] of Object.entries(extra)) query.set(name, value);
        return '/studio' + (query.size ? '?' + query : '') + '#' + tab;
    }
    const roomLink = (code, type, id) => workspaceLink('rooms', code, {[type]: id});
    const chatLink = code => workspaceLink('chat', code);

    function tabs(name, active, links, href = key => '#' + key) {
        return el('nav', {class: 'cal-tabs', 'aria-label': name},
            Object.entries(links).map(([key, text]) =>
                el('a', {href: href(key), 'aria-current': active === key && 'page'}, text)));
    }
    function roomTabs(code, active) {
        return tabs('채팅방 메뉴', active, {meetings: '약속', tasks: '그룹 할 일', manage: '권한·공지', chat: '설정·예약'},
            key => key === 'chat' ? chatLink(code) : roomLink(code, 'section', key));
    }

    function protect(dialog, dirty, backedUp = () => false) {
        function warnBeforeLeaving(event) {
            if (!dirty()) return;
            event.preventDefault();
            event.returnValue = '';
        }
        dialog.guard = () => !dirty() || env.confirm(backedUp()
            ? '공유하지 않고 이 브라우저에 임시본을 남길까요?'
            : '저장하지 않은 변경을 버리고 닫을까요?');
        env.addEventListener('beforeunload', warnBeforeLeaving);
        dialog.addEventListener('close', () => env.removeEventListener('beforeunload', warnBeforeLeaving), {once: true});
    }

    const groups = [
        {main: 'today', name: '오늘과 활동', links: {today: '오늘', challenges: '챌린지', activity: '활동', profile: '프로필'}},
        {main: 'projects', name: '프로젝트 도구', links: {projects: '내 프로젝트', templates: '템플릿', store: '스토어'}},
        {main: 'month', name: '일정 보기', links: {month: '월간', week: '주간'}},
        {main: 'folders', name: '보관함', links: {folders: '저장한 글', collection: '소장본', saved: '메시지', posts: '내 게시글', notes: '메모 관리'}}
    ];

    const moved = {tasks: '/todo', focus: '/todo#focus', collection: '/collection', reports: '/bug-report#history'};

    function resolve() {
        const hash = location.hash.slice(1);
        const key = /^(projects|templates|challenges)\//.test(hash) ? hash.split('/')[0] : hash;
        if (Object.hasOwn(moved, key)) {
            location.replace(moved[key]);
            return;
        }
        if (key === 'ops' && document.querySelector('[data-admin-console]')) {
            const trace = params.get('trace');
            const query = trace ? '?' + new URLSearchParams({trace}) : '';
            location.replace('/admin/operations' + query);
            return;
        }
        const tab = Object.hasOwn(pages, key) && pages[key] ? key : 'today';
        if (tab === 'month' && openReview && !params.has('embedded')) {
            return {tab, navigation: [], main: null};
        }
        const active = tab === 'trash' ? 'notes' : tab === 'chat' ? 'rooms' : tab;
        const group = groups.find(g => Object.hasOwn(g.links, active));
        const navigation = group ? [tabs(group.name, active, group.links, key => key === 'collection' ? '/collection' : '#' + key)] : [];
        return {tab, navigation, main: group?.main || active};
    }

    function pending({tab, navigation, main}, event) {
        if (event?.type === 'hashchange') env.scrollTo(0, 0);
        const records = document.querySelector('#month-records');
        if (records) records.hidden = tab !== 'month' || !openReview;
        const currentSection = document.querySelector('#planner-current');
        document.querySelectorAll('#studio-nav a, .planner-more a').forEach(a => {
            if (a.hash === '#' + main) {
                a.setAttribute('aria-current', 'page');
                if (currentSection) currentSection.textContent = a.textContent;
            } else a.removeAttribute('aria-current');
        });
        return [...navigation, caption('불러오는 중…')];
    }

    const render = createRouter({
        target: env, root, resolve, pending,
        async load({tab, navigation}) {
            const nodes = await pages[tab]();
            return [...navigation, ...nodes];
        },
        after() {
            root.querySelector('.studio-target')?.focus();
        },
        error(error, {navigation}) {
            return [...navigation, panel(error.message, button('다시 시도', render))];
        }
    });
    const {organizer, folders, trash, chat, quiet} = createOrganizer(env, {render, roomTabs, chatLink, link, title});
    const store = createTemplateStore(env);
    const {projects, templates} = createProjects(env, {store, link, title});
    const view = {render, title, link, label, empty, item, protect};
    const {today, week, month} = createSchedule(env, view, {current, params, openReview});
    const {saved, posts, muted} = createShelf(env, view);
    const notes = createNotes(env, view);
    const rooms = createRooms(env, view, {root, params, current, roomTabs, roomLink, organizer});

    const pages = {
        today, week, saved, month, posts, notes, rooms, muted, folders, trash, chat, quiet,
        activity: () => StudyActivity.activity(),
        profile: () => StudyActivity.profile(render),
        challenges: () => StudyActivity.challenges(render),
        store: () => store.show(),
        projects: () => projects(render, organizer),
        templates: () => templates(render)
    };
    env.addEventListener('pageshow', event => {
        if (event.persisted && ['', '#today', '#week', '#month'].includes(location.hash)) render();
    });
    return render();
}

if (typeof window !== 'undefined') startWorkspace(window);
