// Standalone pages share the feed without enabling banners or a second call UI.
const notificationTitleOnly = document.currentScript?.hasAttribute('data-title-only');
// Keep alert preferences bound to the authenticated session. The inbox always stays current.
let deviceAlerts = null;
function loadDeviceAlerts() {
    if (deviceAlerts) return deviceAlerts;
    const request = StudyClient.request('/api/chat/client/preferences', {cache: 'no-store', redirect: 'error'})
        .then(response => response.ok ? response.json() : null)
        .then(settings => {
            if (deviceAlerts !== request) return deviceAlerts ?? {};
            if (typeof settings?.messages !== 'boolean' || typeof settings.calls !== 'boolean') {
                deviceAlerts = null;
                return {};
            }
            return settings;
        }).catch(() => {
            if (deviceAlerts === request) deviceAlerts = null;
            return {};
        });
    deviceAlerts = request;
    return request;
}
function useDeviceAlerts({messages, calls, online}) {
    deviceAlerts = Promise.resolve({messages, calls, online});
}
const callAlerts = notificationTitleOnly ? null : createCallAlerts({
    markRead: fnMarkRead,
    matchesRead: fnMatchesRead,
    applyReadWatermarks: fnApplyReadWatermarks,
    renderSwitch: renderSettingSwitch,
});
let loadingVisibility = false;
let unreadTitlePrefix = '';
const unreadUpdates = createUnreadUpdates();
const readWatermarks = new Map();
const latestNotifications = new Map();

function fnRevisionKey(value) {
    if (!value) return '';
    const [whole, fraction = ''] = String(value).split('.');
    return `${whole}.${fraction.padEnd(9, '0')}`;
}

function fnNotificationRevision(notification) {
    return fnRevisionKey(notification.updateTime || notification.registerTime);
}

function fnMatchesRead(notification, read) {
    if (read.notificationId != null && String(read.notificationId) !== String(notification.id)) return false;
    if (read.notiGroup != null && (read.notiGroup !== notification.notiGroup || read.url !== notification.url)) return false;
    const revision = fnNotificationRevision(notification);
    return !revision || revision <= fnRevisionKey(read.readBefore);
}

function fnApplyReadWatermarks(notification) {
    const latest = latestNotifications.get(String(notification.id));
    if (latest?.readStatus === 'READ' && fnNotificationRevision(latest) >= fnNotificationRevision(notification)) {
        return {...notification, readStatus: 'READ'};
    }
    for (const read of readWatermarks.values()) {
        if (fnMatchesRead(notification, read)) return {...notification, readStatus: 'READ'};
    }
    return notification;
}

function fnAcceptEvent(notification) {
    const key = String(notification.id);
    const previous = latestNotifications.get(key);
    if (previous) {
        const order = fnNotificationRevision(notification).localeCompare(fnNotificationRevision(previous));
        if (order < 0 || (order === 0 && previous.readStatus === 'READ' && notification.readStatus !== 'READ')) return false;
        if (order === 0 && previous.readStatus === notification.readStatus && previous.message === notification.message && previous.url === notification.url) return false;
    }
    latestNotifications.set(key, notification);
    if (latestNotifications.size > 1000) latestNotifications.delete(latestNotifications.keys().next().value);
    return true;
}

function fnHandleReadEvent(read) {
    if (!read || !read.readBefore) return;
    const key = read.notificationId != null ? `id:${read.notificationId}`
        : read.notiGroup != null ? `target:${read.notiGroup}:${read.url}` : 'all';
    const previous = readWatermarks.get(key);
    if (previous && fnRevisionKey(previous.readBefore) >= fnRevisionKey(read.readBefore)) return;
    readWatermarks.set(key, read);
    latestNotifications.forEach((notification, id) => {
        if (fnMatchesRead(notification, read)) latestNotifications.set(id, {...notification, readStatus: 'READ'});
    });

    const banner = document.getElementById('notification-banner');
    if (banner && banner.dataset.notification) {
        try {
            if (fnMatchesRead(JSON.parse(banner.dataset.notification), read)) banner.classList.add('d-none');
        } catch (error) {
            console.error('알림 표시 상태 처리 오류:', error);
        }
    }
    callAlerts?.handleRead(read);
    if (typeof fnApplyInboxReadEvent === 'function') fnApplyInboxReadEvent(read);
    fnQueueUnreadDot();
}

function bindMemberNavigation() {
    const nav = document.querySelector('.navi');
    if (!nav) return;
    const links = nav.querySelectorAll('a[data-nav-replace]');
    function markPage() {
        const record = currentRecord();
        const currentPath = location.pathname === '/collection' ? '/studio' : location.pathname;
        for (const link of links) {
            const active = record ? link.hasAttribute('data-records-open')
                : link.pathname === currentPath && (!link.search || link.search === location.search);
            markCurrentLink(link, active);
        }
    }
    nav.addEventListener('click', followNavLink);
    markPage();
    if (location.pathname === '/studio') window.addEventListener('hashchange', markPage);
}

function initNotificationUi() {
    bindMemberNavigation();
    fnInitSettingsMenu();

    const notificationBanner = fnEnsureBanner();
    notificationBanner.querySelector('.btn-close').addEventListener('click', function(event) {
        event.stopPropagation();
        notificationBanner.classList.add('d-none');
    });
}

document.addEventListener('DOMContentLoaded', function() {
    window.addEventListener('storage', event => {
        if (event.key === 'study.chat.alert.changed') deviceAlerts = null;
    });
    if (document.body.classList?.contains('board-view-page')) fnNotificationArrived();
    if (!notificationTitleOnly) initNotificationUi();
    let stopFeed = startNotificationFeed();
    window.addEventListener('pagehide', () => {
        stopFeed();
        callAlerts?.dispose();
    });
    window.addEventListener('pageshow', event => {
        if (event.persisted) {
            deviceAlerts = null;
            stopFeed = startNotificationFeed();
        }
    });
});

function createFeedStatus() {
    if (notificationTitleOnly) return null;
    const button = document.getElementById('notification-connection') || document.createElement?.('button');
    if (!button) return null;
    button.id = 'notification-connection';
    button.type = 'button';
    button.disabled = true;
    button.setAttribute('aria-live', 'polite');
    button.className = 'position-fixed top-0 start-50 translate-middle-x badge text-bg-warning';
    button.style.zIndex = '1080';
    button.hidden = true;
    document.body?.append?.(button);
    return button;
}

function feedListener(handle, errorMessage) {
    if (notificationTitleOnly) return fnQueueUnreadDot;
    return event => {
        try {
            handle(JSON.parse(event.data));
        } catch (error) {
            console.error(errorMessage, error);
        }
    };
}

function startNotificationFeed() {
    let closed = false;
    let stream = null;
    let retryTimer;
    let failures = 0;
    const state = createFeedStatus();
    callAlerts?.restore().catch(() => {});

    function retry() {
        if (closed || retryTimer) return;
        stream.close();
        if (state) {
            state.hidden = false;
            state.textContent = '알림 다시 연결 중';
        }
        if (failures >= 5) {
            if (state) {
                state.disabled = false;
                state.textContent = '알림 연결 끊김 · 다시 연결';
                state.onclick = reconnect;
            }
            return;
        }

        const delay = Math.min(60_000, 3_000 * 2 ** failures);
        failures++;
        retryTimer = setTimeout(() => {
            retryTimer = null;
            if (!closed) connect();
        }, delay);
    }

    function reconnect() {
        state.disabled = true;
        state.textContent = '알림 다시 연결 중';
        failures = 0;
        if (!closed) connect();
    }

    async function connect() {
        // EventSource cannot read Retry-After. Wait out a short burst limit on the count request first.
        await fnUpdateUnreadDot();
        if (closed) return;
        stream = new EventSource('/api/notification/stream');
        stream.addEventListener('notification-read', feedListener(fnHandleReadEvent, '알림 읽음 동기화 오류:'));
        stream.addEventListener('notification', feedListener(fnReceiveNotification, 'SSE 메시지 처리 오류:'));
        stream.onopen = () => {
            if (closed) return;
            window.StudyVersion?.check();
            if (state) state.hidden = true;
            if (failures) fnQueueUnreadDot();
            failures = 0;
        };
        stream.onerror = retry;
    }

    connect();
    return () => {
        closed = true;
        if (retryTimer) clearTimeout(retryTimer);
        unreadUpdates.cancel();
        if (state) state.hidden = true;
        stream?.close();
    };
}

function fnReceiveNotification(event) {
    const notification = fnApplyReadWatermarks(event);
    if (!fnAcceptEvent(notification) || !notification.message) return;

    fnQueueUnreadDot();
    if (typeof fnUpdateInbox === 'function') fnUpdateInbox(notification);

    if (notification.readStatus === 'READ') {
        if (typeof fnMarkInboxItemRead === 'function') fnMarkInboxItemRead(notification.id);
        const banner = document.getElementById('notification-banner');
        if (banner && String(banner.dataset.notificationId) === String(notification.id)) {
            banner.classList.add('d-none');
        }
    }

    if (notification.notiGroup === 'CALL') {
        loadDeviceAlerts().then(alerts => {
            if (notification.readStatus === 'READ' || alerts.calls === true)
                return callAlerts.receive(fnApplyReadWatermarks(notification));
        }).catch(error => console.error('통화 알림 처리 오류:', error));
        return;
    }
    if (notification.readStatus && notification.readStatus !== 'UNREAD') return;
    if (notification.notiGroup !== 'CHAT') return fnShowBanner(notification);
    loadDeviceAlerts().then(alerts => {
        if (alerts.messages === true && fnApplyReadWatermarks(notification).readStatus !== 'READ') {
            fnShowBanner(notification);
        }
    });
}

function fnShowBanner(notification) {
    const banner = fnEnsureBanner();
    banner.querySelector('#notification-message').textContent = notification.message;
    banner.classList.remove('d-none');
    banner.style.cursor = 'pointer';
    banner.dataset.notificationId = notification.id || '';
    banner.dataset.notification = JSON.stringify(notification);
    banner.onclick = function() {
        banner.classList.add('d-none');
        fnOpenAfterRead(notification.id, notification.notiGroup, notification.url, notification.targetId, notification.commentId, notification.replyId);
    };

    setTimeout(() => banner.classList.add('d-none'), 5000);
}

function fnEnsureBanner() {
    const existing = document.getElementById('notification-banner');
    if (existing) return existing;

    const banner = document.createElement('div');
    banner.id = 'notification-banner';
    banner.className = 'alert alert-info d-none position-fixed top-0 end-0 m-3';
    banner.setAttribute('role', 'alert');
    banner.innerHTML = '<span id="notification-message">새 알림</span>'
        + '<button type="button" class="btn-close" aria-label="Close">닫기</button>';
    document.body.appendChild(banner);
    return banner;
}

function renderSettingSwitch(control, enabled) {
    control.setAttribute('aria-checked', String(enabled));
    control.querySelector('[data-switch-state]').textContent = enabled ? control.dataset.on : control.dataset.off;
}

function bindMobileLinks(settings, shortcuts, mobile, close) {
    // Move the actual links so the active page, avatar and navigation behavior stay in sync.
    const nav = settings.parentElement;
    const rail = Array.from(nav.children);
    const records = nav.querySelector('.nav-records');
    const extras = rail.filter(item => item !== records && item.hasAttribute('data-nav-more'));
    function layout() {
        close();
        if (mobile.matches) {
            shortcuts.prepend(records, ...extras);
            nav.querySelector('.notification-dot').before(nav.querySelector('.nav-write'));
        } else {
            nav.append(...rail);
        }
    }
    if (mobile.matches) layout();
    if (mobile.addEventListener) mobile.addEventListener('change', layout);
    else mobile.addListener(layout);
}

function bindRecordsMenu() {
    const menu = document.getElementById('records-menu');
    document.querySelector('.record-open')?.addEventListener('click', openRecordsMenu);
    // A record link can change only the hash, leaving the current dialog mounted.
    menu?.addEventListener('click', event => {
        if (event.defaultPrevented) return;
        if (event.target.closest('a[href]') ||
            (event.target === menu && event.clientX < menu.getBoundingClientRect().left)) {
            menu.close();
        }
    });
    return menu;
}

function fnInitSettingsMenu() {
    const settings = document.querySelector('.nav-settings');
    const toggle = document.getElementById('navSettingsToggle');
    const menu = document.getElementById('navSettingsMenu');
    if (!settings || !toggle || !menu) return;

    const shortcuts = document.getElementById('navMoreLinks');
    const recordsMenu = bindRecordsMenu();
    const preferences = document.getElementById('navPreferencesOpen');
    const back = document.getElementById('navPreferencesBack');
    const mobile = window.matchMedia?.('(max-width: 840px)');

    function close() {
        settings.classList.remove('open');
        toggle.setAttribute('aria-expanded', 'false');
        menu.setAttribute('aria-hidden', 'true');
        menu.classList.remove('show-preferences');
    }

    window.addEventListener('pagehide', () => {
        if (recordsMenu?.open) recordsMenu.close();
        if (settings.classList.contains('open')) close();
    });

    if (mobile && shortcuts) bindMobileLinks(settings, shortcuts, mobile, close);

    function loadPreferences() {
        fnLoadMemberVisibility();
        callAlerts.loadPreference();
    }

    document.getElementById('call-alert-switch')?.addEventListener('click', callAlerts.togglePreference);
    document.getElementById('profile-public-switch')?.addEventListener('click', fnSetMemberVisibility);
    toggle.addEventListener('click', () => {
        if (settings.classList.contains('open')) return close();
        settings.classList.add('open');
        toggle.setAttribute('aria-expanded', 'true');
        menu.setAttribute('aria-hidden', 'false');
        menu.scrollTop = 0;
        if (!mobile?.matches) loadPreferences();
    });
    preferences?.addEventListener('click', () => {
        menu.classList.add('show-preferences');
        menu.scrollTop = 0;
        back.focus();
        loadPreferences();
    });
    back?.addEventListener('click', () => {
        menu.classList.remove('show-preferences');
        menu.scrollTop = 0;
        preferences.focus();
    });

    document.addEventListener('click', event => {
        if (settings.classList.contains('open') && (!settings.contains(event.target) || event.target.closest('a'))) close();
    });
    document.addEventListener('keydown', event => {
        if (event.key === 'Escape' && settings.classList.contains('open')) {
            if (menu.classList.contains('show-preferences')) return back.click();
            close();
            toggle.focus();
        }
    });
}

function fnSetUnreadDot(unreadCount) {
    const count = Number(unreadCount);
    if (!Number.isSafeInteger(count) || count < 0) return;
    const hasUnread = count > 0;
    const label = hasUnread ? (count > 99 ? '99+' : String(count)) : '';

    // Only remove the prefix we added, keeping the page's own title intact.
    const title = document.title || '';
    const base = title.startsWith(unreadTitlePrefix) ? title.slice(unreadTitlePrefix.length) : title;
    unreadTitlePrefix = label ? `(${label}) ` : '';
    const nextTitle = unreadTitlePrefix + base;
    if (title !== nextTitle) document.title = nextTitle;

    const notificationNavIcon = document.getElementById('notification-nav-icon');
    if (!notificationNavIcon) return;

    notificationNavIcon.classList.toggle('active', hasUnread);
    notificationNavIcon.setAttribute('aria-label', hasUnread ? `미확인 알림 ${count}개` : '미확인 알림 없음');

    const unreadCountBadge = document.getElementById('notification-unread-count');
    if (!unreadCountBadge) return;

    unreadCountBadge.textContent = label;
    unreadCountBadge.setAttribute('aria-hidden', hasUnread ? 'false' : 'true');
}

// SSE can replay up to 100 cached notifications on connect. Group their count reads,
// and queue just one follow-up if another change arrives while a read is in flight.
function createUnreadUpdates() {
    let revision = 0;
    let timer = null;
    let dirty = false;

    async function refresh() {
        const request = ++revision;
        try {
            const data = await readJson('/api/notification/count/unread');
            if (request === revision && data.result > 0) fnSetUnreadDot(data.count);
        } catch (error) {
            console.error('읽지 않은 알림 수 조회 오류:', error);
        }
    }

    function queue() {
        revision++;
        dirty = true;
        if (timer !== null) return;
        const current = setTimeout(async () => {
            dirty = false;
            await refresh();
            if (timer !== current) return;
            timer = null;
            if (dirty) queue();
        }, 500);
        timer = current;
    }

    function cancel() {
        if (timer !== null) clearTimeout(timer);
        timer = null;
        dirty = false;
        revision++;
    }

    return {queue, refresh, cancel};
}

function fnQueueUnreadDot() {
    unreadUpdates.queue();
}

function fnUpdateUnreadDot() {
    return unreadUpdates.refresh();
}

async function fnChangeNotification(path, method, headers) {
    const data = await StudyClient.json('/api/notification/' + path,
        {method, credentials: 'include', headers}, {checkResult: true});
    if (!data) throw new Error('알림 상태를 확인할 수 없습니다.');
    return data;
}

async function fnMarkRead(id) {
    if (!id) return false;
    try {
        const {result} = await fnChangeNotification(`mark-as-read?id=${encodeURIComponent(id)}`, 'PATCH', {
            'Content-Type': 'application/json; charset=utf-8',
        });
        const updated = result > 0;
        if (updated) fnQueueUnreadDot();
        return updated;
    } catch (error) {
        console.error('알림 읽음 처리 오류:', error);
        return false;
    }
}

// Only the next matching page in this tab can acknowledge a successful open.
const readOnArrivalGroups = new Set(['FAVORITE', 'COMMENT', 'REPLY', 'CHAT']);
const pendingOpenKey = 'study:open-notification';
let pendingOpenId = takePendingOpen();

function takePendingOpen() {
    try {
        const raw = sessionStorage.getItem(pendingOpenKey);
        if (!raw) return;
        sessionStorage.removeItem(pendingOpenKey);
        const pending = JSON.parse(raw);
        if (pending.expires > Date.now() && pending.href === location.pathname + location.search) return pending.id;
    } catch { /* Keep the notification unread if this tab cannot store the handoff. */ }
}

function fnNotificationArrived() {
    const id = pendingOpenId;
    pendingOpenId = null;
    if (id) return fnMarkRead(id);
}

function fnOpenAfterRead(id, group, url, targetId, commentId, replyId) {
    if (readOnArrivalGroups.has(group)) {
        return fnNotificationMove(group, url, targetId, commentId, replyId, id);
    }
    return fnMarkRead(id).then(updated => {
        if (!updated) {
            alert('알림 읽음 처리에 실패했습니다. 다시 시도해주세요.');
            return;
        }
        fnNotificationMove(group, url, targetId, commentId, replyId);
    });
}

function markCurrentLink(link, active) {
    if (active) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
}

function currentRecord() {
    if (location.pathname === '/studio') {
        return location.hash === '#month' && new URLSearchParams(location.search).get('review') === '1'
            ? '/studio?review=1#month' : null;
    }
    if (location.pathname === '/diary' || location.pathname === '/diary/write') return '/diary/list';
    return ['/memos', '/diary/list', '/todo/week'].includes(location.pathname) ? location.pathname : null;
}

function openRecordsMenu(event) {
    const menu = document.getElementById('records-menu');
    if (!menu?.showModal) return false;
    event.preventDefault();
    const active = currentRecord();
    for (const item of menu.querySelectorAll('a')) {
        markCurrentLink(item, item.getAttribute('href') === active);
    }
    menu.showModal();
    return true;
}

function followNavLink(event) {
    const link = event.target.closest('.navi a[data-nav-replace]');
    if (!link || event.defaultPrevented || event.button !== 0 ||
        event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    if (link.dataset?.recordsOpen != null && openRecordsMenu(event)) return;
    event.preventDefault();
    location.replace(link.href);
}

function renderMemberVisibility(control, data, fallback) {
    if (!['PRIVATE', 'PUBLIC'].includes(data?.visibility)) throw new Error(data?.message || fallback);
    renderSettingSwitch(control, data.visibility === 'PUBLIC');
}

async function fnLoadMemberVisibility() {
    const control = document.getElementById('profile-public-switch');
    if (!control || loadingVisibility || control.dataset.saving) return;
    loadingVisibility = true;
    control.disabled = true;
    try {
        const data = await StudyClient.json('/api/mobile/auth/me', {credentials: 'include', cache: 'no-store'});
        renderMemberVisibility(control, data, '프로필 공개 설정 조회 실패');
        control.disabled = false;
    } catch (error) {
        control.querySelector('[data-switch-state]').textContent = '조회 실패';
        console.error('프로필 공개 설정 조회 오류:', error);
    } finally {
        loadingVisibility = false;
    }
}

async function fnSetMemberVisibility(event) {
    const control = event.currentTarget;
    if (control.disabled) return;
    const visibility = control.getAttribute('aria-checked') === 'true' ? 'PRIVATE' : 'PUBLIC';
    control.disabled = true;
    control.dataset.saving = 'true';
    const fallback = '공개 설정 저장에 실패했습니다.';
    try {
        const data = await StudyClient.json('/api/member/visibility', {
            method: 'PATCH', credentials: 'include', jsonBody: {visibility},
        }, {checkResult: true, fallback});
        renderMemberVisibility(control, data, fallback);
    } catch (error) {
        alert(error.message || fallback);
    } finally {
        delete control.dataset.saving;
        control.disabled = false;
    }
}

function fnNavigationLogout() {
    StudyClient.request('/api/member/logout', {
        method: 'POST',
        credentials: 'include',
    })
    .then((response) => response.json())
    .then((json) => {
        if (json.result > 0) {
            location.replace('/member/login');
            return;
        }

        alert('다시 시도하여주십시오');
    })
    .catch(() => {
        alert('로그아웃에 실패했습니다.');
    });
}

function fnDetail(email) {
    location.replace(`/member/detail?email=` + email);
}

function fnPaymentDestination(url) {
    if (url === 'support-received' || url === 'support-sent') {
        return '/account/payments?tab=' + url.slice(8);
    }
    if (/^split-[1-9]\d*$/.test(url)) return '/account/payments?bill=' + url.slice(6);
    if (url === 'template-sales') return '/studio?orders=sales#store';
    if (url === 'template-orders') return '/studio?orders=purchases#store';
    return '/account/transactions?account=' + encodeURIComponent(url);
}

function fnAdminDestination(url, targetId) {
    if (typeof url !== 'string') return;
    if (url === '/todo') return /^[1-9]\d*$/.test(targetId) ? '/todo?task=' + targetId : url;
    if (url === '/studio#ops' || url === '/admin/operations') return url;
    if (url.startsWith('/admin/report') || url.startsWith('/admin/appeal')) return url;
    if (/^\/studio#challenges\/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(url)) return url;
}

function fnNotificationDestination(group, url, targetId, commentId, replyId) {
    switch (group) {
        case 'TASK':
        case 'MEETING': {
            const query = new URLSearchParams({room: url});
            if (targetId) query.set(group.toLowerCase(), targetId);
            return '/studio?' + query + '#rooms';
        }
        case 'CHAT': {
            const message = targetId ? '&messageId=' + encodeURIComponent(targetId) : '';
            return '/chat/chatRoom?roomId=' + encodeURIComponent(url) + '&joinedOnly=true' + message;
        }
        case 'CALL':
            return callAlerts.parseUrl(url)?.url;
        case 'FOLLOW':
            return '/follow/follower';
        case 'COMMENT':
        case 'REPLY': {
            if (!/^[1-9]\d*$/.test(url)) return;
            const query = new URLSearchParams({id: url});
            if (/^[1-9]\d*$/.test(commentId)) {
                query.set('commentId', commentId);
                if (group === 'REPLY' && /^[1-9]\d*$/.test(replyId)) query.set('replyId', replyId);
            }
            return '/comment?' + query;
        }
        case 'FAVORITE':
            return '/board/view?id=' + encodeURIComponent(url);
        case 'TRAN':
            return fnPaymentDestination(url);
        case 'ADMIN':
            return fnAdminDestination(url, targetId);
    }
}

function fnNotificationMove(group, url, targetId, commentId, replyId, readOnArrival) {
    const href = fnNotificationDestination(group, url, targetId, commentId, replyId);
    if (!href) return;
    if (readOnArrival && readOnArrivalGroups.has(group)) {
        const pending = {id: readOnArrival, href, expires: Date.now() + 60_000};
        try {
            sessionStorage.setItem(pendingOpenKey, JSON.stringify(pending));
        } catch { /* Navigation is still available with storage disabled. */ }
    }
    window.location.href = href;
}
