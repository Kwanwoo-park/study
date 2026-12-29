// Standalone pages share the feed without enabling banners or a second call UI.
const notificationTitleOnly = document.currentScript?.hasAttribute('data-title-only');
// Keep alert preferences bound to the authenticated session. The inbox always stays current.
let deviceAlerts = null;
function loadDeviceAlerts() {
    if (deviceAlerts) return deviceAlerts;
    const request = fetch('/api/chat/client/preferences', {cache: 'no-store', redirect: 'error'})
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
let unreadRequest = 0;
let unreadTimer = null;
let unreadDirty = false;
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

function initNotificationUi() {
    const nav = document.querySelector('.navi');
    if (nav) {
        nav.addEventListener('click', followNavLink);
        const links = nav.querySelectorAll('a[data-nav-replace]');
        function markPage() {
            const record = currentRecord();
            for (const link of links) {
                const active = record ? link.hasAttribute('data-records-open')
                    : link.pathname === location.pathname && (!link.search || link.search === location.search);
                if (active) link.setAttribute('aria-current', 'page');
                else link.removeAttribute('aria-current');
            }
        }
        markPage();
        if (location.pathname === '/studio') window.addEventListener('hashchange', markPage);
    }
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

function startNotificationFeed() {
    let closed = false;
    let stream = null;
    let retryTimer;
    let failures = 0;
    const state = notificationTitleOnly ? null :
        document.getElementById('notification-connection') || document.createElement?.('button');
    if (state) {
        state.id = 'notification-connection';
        state.type = 'button';
        state.disabled = true;
        state.setAttribute('aria-live', 'polite');
        state.className = 'position-fixed top-0 start-50 translate-middle-x badge text-bg-warning';
        state.style.zIndex = '1080';
        state.hidden = true;
        document.body?.append?.(state);
    }
    callAlerts?.restore().catch(() => {});

    function listener(handle, errorMessage) {
        if (notificationTitleOnly) return fnQueueUnreadDot;
        return event => {
            try {
                handle(JSON.parse(event.data));
            } catch (error) {
                console.error(errorMessage, error);
            }
        };
    }

    async function connect() {
        // EventSource cannot read Retry-After. Wait out a short burst limit on the count request first.
        await fnUpdateUnreadDot();
        if (closed) return;
        stream = new EventSource('/api/notification/stream');
        stream.addEventListener('notification-read', listener(fnHandleReadEvent, '알림 읽음 동기화 오류:'));
        stream.addEventListener('notification', listener(fnReceiveNotification, 'SSE 메시지 처리 오류:'));
        stream.onopen = () => {
            if (closed) return;
            if (state) state.hidden = true;
            if (failures) fnQueueUnreadDot();
            failures = 0;
        };
        stream.onerror = () => {
            if (closed) return;
            if (state) {
                state.textContent = '알림 다시 연결 중';
                state.hidden = false;
            }
            if (retryTimer) return;
            stream.close();
            if (failures >= 5) {
                if (state) {
                    state.disabled = false;
                    state.textContent = '알림 연결 끊김 · 다시 연결';
                    state.onclick = () => {
                        state.disabled = true;
                        failures = 0;
                        state.textContent = '알림 다시 연결 중';
                        if (!closed) connect();
                    };
                }
                return;
            }
            const delay = Math.min(60000, 3000 * 2 ** failures++);
            retryTimer = setTimeout(() => {
                retryTimer = null;
                if (!closed) connect();
            }, delay);
        };
    }

    connect();
    return () => {
        closed = true;
        if (retryTimer) clearTimeout(retryTimer);
        if (unreadTimer !== null) clearTimeout(unreadTimer);
        unreadTimer = null;
        unreadDirty = false;
        unreadRequest++;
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
    if (!notification.readStatus || notification.readStatus === 'UNREAD') {
        if (notification.notiGroup === 'CHAT') {
            loadDeviceAlerts().then(alerts => {
                if (alerts.messages === true && fnApplyReadWatermarks(notification).readStatus !== 'READ')
                    fnShowBanner(notification);
            });
            return;
        }
        fnShowBanner(notification);
    }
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

function fnInitSettingsMenu() {
    const settings = document.querySelector('.nav-settings');
    const toggle = document.getElementById('navSettingsToggle');
    const menu = document.getElementById('navSettingsMenu');
    if (!settings || !toggle || !menu) return;

    const shortcuts = document.getElementById('navMoreLinks');
    const recordsMenu = document.getElementById('records-menu');
    const preferences = document.getElementById('navPreferencesOpen');
    const back = document.getElementById('navPreferencesBack');
    const mobile = window.matchMedia?.('(max-width: 840px)');

    function close() {
        settings.classList.remove('open');
        toggle.setAttribute('aria-expanded', 'false');
        menu.setAttribute('aria-hidden', 'true');
        menu.classList.remove('show-preferences');
    }

    // A record link can change only the hash, leaving the current dialog mounted.
    recordsMenu?.addEventListener('click', event => {
        if (event.target.closest('a[href]')) recordsMenu.close();
    });
    window.addEventListener('pagehide', () => {
        if (recordsMenu?.open) recordsMenu.close();
        if (settings.classList.contains('open')) close();
    });

    // Move the actual links so the active page, avatar and navigation behavior stay in sync.
    if (mobile && shortcuts) {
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
function fnQueueUnreadDot() {
    unreadRequest++;
    unreadDirty = true;
    if (unreadTimer !== null) return;
    const timer = setTimeout(async () => {
        unreadDirty = false;
        await fnUpdateUnreadDot();
        if (unreadTimer !== timer) return;
        unreadTimer = null;
        if (unreadDirty) fnQueueUnreadDot();
    }, 500);
    unreadTimer = timer;
}

async function fnUpdateUnreadDot() {
    const request = ++unreadRequest;
    try {
        const data = await readJson('/api/notification/count/unread');
        if (request === unreadRequest && data.result > 0) fnSetUnreadDot(data.count);
    } catch (error) {
        console.error('읽지 않은 알림 수 조회 오류:', error);
    }
}

async function fnMarkRead(id) {
    if (!id) return false;
    try {
        const response = await fetch(`/api/notification/mark-as-read?id=${encodeURIComponent(id)}`, {
            method: 'PATCH',
            headers: {'Content-Type': 'application/json; charset=utf-8'},
            credentials: 'include',
        });
        const {result} = await response.json();
        const updated = result > 0;
        if (updated) fnQueueUnreadDot();
        return updated;
    } catch (error) {
        console.error('알림 읽음 처리 오류:', error);
        return false;
    }
}

// Only the next matching page in this tab can acknowledge a successful open.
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
    if (['FAVORITE', 'COMMENT', 'REPLY', 'CHAT'].includes(group)) {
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

function currentRecord() {
    if (location.pathname === '/studio') {
        return location.hash === '#month' && new URLSearchParams(location.search).get('review') === '1'
            ? '/studio?review=1#month' : null;
    }
    if (location.pathname === '/diary' || location.pathname === '/diary/write') return '/diary/list';
    return ['/memos', '/diary/list', '/todo/week'].includes(location.pathname) ? location.pathname : null;
}

function followNavLink(event) {
    const link = event.target.closest('.navi a[data-nav-replace]');
    if (!link || event.defaultPrevented || event.button !== 0 ||
        event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    if (link.dataset?.recordsOpen != null) {
        const menu = document.getElementById('records-menu');
        if (menu?.showModal) {
            event.preventDefault();
            const active = currentRecord();
            for (const item of menu.querySelectorAll('a')) {
                if (item.getAttribute('href') === active) item.setAttribute('aria-current', 'page');
                else item.removeAttribute('aria-current');
            }
            menu.showModal();
            return;
        }
    }
    event.preventDefault();
    location.replace(link.href);
}

async function fnLoadMemberVisibility() {
    const control = document.getElementById('profile-public-switch');
    if (!control || loadingVisibility || control.dataset.saving) return;
    loadingVisibility = true;
    control.disabled = true;
    try {
        const response = await fetch('/api/mobile/auth/me', {credentials: 'include', cache: 'no-store'});
        const {visibility} = await response.json();
        if (!response.ok || !['PRIVATE', 'PUBLIC'].includes(visibility)) throw new Error('프로필 공개 설정 조회 실패');
        renderSettingSwitch(control, visibility === 'PUBLIC');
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
    try {
        const response = await fetch('/api/member/visibility', {
            method: 'PATCH',
            headers: {'Content-Type': 'application/json; charset=utf-8'},
            credentials: 'include',
            body: JSON.stringify({visibility}),
        });
        const data = await response.json();
        if (!response.ok || data.result < 0 || !['PRIVATE', 'PUBLIC'].includes(data.visibility)) {
            throw new Error(data.message || '공개 설정 저장에 실패했습니다.');
        }
        renderSettingSwitch(control, data.visibility === 'PUBLIC');
    } catch (error) {
        alert(error.message || '공개 설정 저장에 실패했습니다.');
    } finally {
        delete control.dataset.saving;
        control.disabled = false;
    }
}

function fnNavigationLogout() {
    fetch('/api/member/logout', {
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

function fnNotificationMove(group, url, targetId, commentId, replyId, readOnArrival) {
    function navigate(href) {
        if (readOnArrival) {
            try {
                sessionStorage.setItem(pendingOpenKey, JSON.stringify({id: readOnArrival, href, expires: Date.now() + 60000}));
            } catch { /* Navigation is still available with storage disabled. */ }
        }
        window.location.href = href;
    }
    if (group === 'TASK' || group === 'MEETING') {
        const query = new URLSearchParams({room:url});
        if (targetId) query.set(group.toLowerCase(),targetId);
        window.location.href = '/studio?' + query + '#rooms';
        return;
    }
    if (group == "CHAT")
        navigate('/chat/chatRoom?roomId=' + encodeURIComponent(url) + '&joinedOnly=true' + (targetId ? '&messageId=' + encodeURIComponent(targetId) : ''));
    else if (group == "CALL") {
        const call = callAlerts.parseUrl(url);
        if (call) window.location.href = call.url;
    }
    else if (group === 'FOLLOW') window.location.href = '/follow/follower';
    else if ((group === 'COMMENT' || group === 'REPLY') && /^[1-9]\d*$/.test(url)) {
        const query = new URLSearchParams({id: url});
        if (/^[1-9]\d*$/.test(commentId)) {
            query.set('commentId', commentId);
            if (group === 'REPLY' && /^[1-9]\d*$/.test(replyId)) query.set('replyId', replyId);
        }
        navigate('/comment?' + query);
    }
    else if (group == "FAVORITE")
        navigate('/board/view?id=' + encodeURIComponent(url));
    else if (group === "TRAN" && (url === 'support-received' || url === 'support-sent'))
        window.location.href = '/account/payments?tab=' + url.slice(8);
    else if (group === "TRAN" && /^split-[1-9][0-9]*$/.test(url))
        window.location.href = '/account/payments?bill=' + url.slice(6);
    else if (group === 'TRAN' && (url === 'template-sales' || url === 'template-orders'))
        window.location.href = '/studio?orders=' + (url === 'template-sales' ? 'sales' : 'purchases') + '#store';
    else if (group == "TRAN")
        window.location.href = `/account/transactions?account=` + encodeURIComponent(url);
    else if (group === 'ADMIN' && url === '/todo' && /^[1-9][0-9]*$/.test(targetId))
        window.location.href = '/todo?task=' + targetId;
    else if (group == "ADMIN" && typeof url === 'string'
            && (/^\/studio#challenges\/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(url) || url === '/todo' || url === '/studio#ops' || url === '/admin/operations' || url.startsWith('/admin/report') || url.startsWith('/admin/appeal')))
        window.location.href = url;
}
