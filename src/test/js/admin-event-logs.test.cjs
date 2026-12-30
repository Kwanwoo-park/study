const {test} = require('node:test');
const {mountEventLogs} = require('../../main/resources/static/js/admin/event-logs.mjs');
const assert = require('node:assert/strict');
const {Element, run, templateElements, tick} = require('./admin-fixture.cjs');

function setup(respond, search = '') {
    const elements = templateElements('event_logs', 'event');
    elements.hours.value = '24';
    elements.detail.showModal = () => elements.detail.open = true;
    elements.detail.close = () => { elements.detail.open = false; elements.detail.trigger('close'); };
    const calls = [], options = [], timers = new Set();
    const lifecycle = new EventTarget();
    const document = {hidden:false, getElementById:id => elements[id.replace('event-','')], createElement:() => new Element()};
    const context = {document, AbortController, location:{search}, addEventListener: lifecycle.addEventListener.bind(lifecycle),
        setInterval(fn) { const timer = {fn}; timers.add(timer); return timer; }, clearInterval: timer => timers.delete(timer),
        fetch:async (url, requestOptions) => {calls.push(url); options.push(requestOptions); return respond(url, calls.length);} };
    mountEventLogs(run(context, 'core/client', 'core/ui'));
    return {elements,calls,options,document,lifecycle,timers,refresh:() => timers.forEach(timer => timer.fn())};
}
const response = (entries=[], nextBeforeId=null) => ({ok:true,status:200,json:async()=>({entries,nextBeforeId,retentionDays:7,diagnostics:{enabled:true}})});

const detailResponse = (body, status = 200) => ({ok:status < 400, status, json:async()=>body});
const detailEntry = {id:12, broker:'REDIS', route:'REALTIME_NOTIFICATION', destination:'notification-events', operation:'PUBLISH',
    outcome:'NO_SUBSCRIBERS', referenceId:42, itemCount:1, attempt:null, subscriberCount:0, instanceId:'node-1', occurredAt:'2026-09-26T10:01:02.123456'};

test('Redis link filters logs, loading details pauses refresh and preserves list position', async () => {
    const app = setup(url => url.includes('/event-logs/12') ? detailResponse(detailEntry) : response([detailEntry]), '?broker=REDIS');
    await tick();
    assert.equal(app.calls.length, 1);
    assert.match(app.calls[0], /broker=REDIS/);
    const row = app.elements.list.children[0];
    assert.equal(row.attributes.role, 'button'); assert.equal(row.attributes['aria-haspopup'], 'dialog');
    let prevented = false;
    await row.trigger('keydown', {key:'Enter', preventDefault(){prevented = true;}}); await tick();
    assert.equal(prevented,true); assert.equal(app.elements.detail.open,true);
    assert.equal(app.calls[1],'/api/admin/event-logs/12');
    assert.equal(app.options[1].credentials,'same-origin'); assert.equal(app.options[1].cache,'no-store');
    const content = app.elements['detail-content'].textContent;
    assert.match(content, /알림 ID\s*42/);
    assert.match(content, /Redis 구독 연결 수\s*0/);
    assert.ok(content.includes(detailEntry.instanceId));
    app.elements.auto.checked = true; app.refresh(); await tick(); assert.equal(app.calls.length,2);
    await app.elements['detail-close'].trigger('click');
    assert.equal(app.elements.detail.open,false); assert.equal(row.focused,true);
    assert.equal(app.elements.list.children[0],row);
    app.refresh(); await tick(); assert.equal(app.calls.length,3);
});

test('monitor restores exactly one polling interval after a cached page returns', async () => {
    const app = setup(() => response());
    await tick();
    app.elements.auto.checked = true;
    app.lifecycle.dispatchEvent(new Event('pagehide'));
    assert.equal(app.timers.size, 0);
    for (let i = 0; i < 2; i++) {
        app.lifecycle.dispatchEvent(Object.assign(new Event('pageshow'), {persisted: true}));
    }
    assert.equal(app.timers.size, 1);
    app.document.hidden = true;
    app.refresh();
    assert.equal(app.calls.length, 1);
    app.document.hidden = false;
    app.refresh();
    await tick();
    assert.equal(app.calls.length, 2);
});
