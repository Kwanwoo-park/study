const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const source = readFileSync(join(__dirname, '../../main/resources/static/js/chat/message-view.js'), 'utf8');

test('call cards keep the caller, time and duration without message actions and localize missed calls', () => {
    const document = {
        createElement: () => ({dataset: {}, children: [], append(...nodes) { this.children.push(...nodes); },
            setAttribute(name, value) { this[name] = value; }}),
        createElementNS: (namespaceURI, tag) => ({...document.createElement(), namespaceURI, tag}),
    };
    const context = {document, window: {chatImagePreview: {normalizeSources: () => []}}};
    vm.runInNewContext(source, context);
    const view = context.createMessageView({email: 'me', isAdmin: true});
    function draw(message, email = 'me') {
        const data = {type: 'CALL', id: 'record', message, member: {email, name: '발신자'}};
        const row = view.createRow(data);
        const [header, main, time] = row.children[0].children;
        assert.equal(header.className, 'chat-message-header');
        assert.equal(time.className, 'chat-message-time');
        assert.equal(main.children.length, 1);
        const card = main.children[0].children[0];
        assert.equal(card.className, 'chat-call-card');
        const [icon, title, detail] = card.children;
        assert.equal(icon.tag, 'svg');
        assert.equal(view.displayText(data), title.textContent + ' · ' + detail.textContent);
        return {icon: icon.children[0].d, detail: detail.textContent};
    }
    const voice = draw('음성 통화 · 1:02:03');
    const video = draw('영상 통화 · 03:12', 'other');
    assert.notEqual(voice.icon, video.icon);
    assert.equal(voice.detail, '1:02:03');
    assert.equal(video.detail, '03:12');
    assert.equal(draw('영상 통화 · 응답 없음').detail, '응답 없음');
    assert.equal(draw('음성 통화 · 응답 없음', 'other').detail, '부재중');
    assert.equal(view.displayText({type: 'TALK', message: '음성 통화 · 응답 없음'}), '음성 통화 · 응답 없음');
});
