const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, setupOperations, tick} = require('./admin-fixture.cjs');
const {createAuditHistory} = require('../../main/resources/static/js/admin/audit-history.mjs');

function history(respond) {
    const calls = [];
    const context = {
        URLSearchParams, document:{createElement:() => new Element()},
        async fetch(path) {
            calls.push(path);
            return respond(path);
        }
    };
    setupOperations(context);
    const render = createAuditHistory(context);
    const [root] = render();
    const nodes = node => [node, ...node.children.filter(child => child instanceof Element).flatMap(nodes)];
    const find = test => nodes(root).find(test);
    const buttons = name => nodes(root).filter(node => node.onclick && node.textContent === name);
    return {root, calls, find, buttons, form:find(node => node.attributes.role === 'search')};
}

const item = {at:'2026-12-29T12:00:00', label:'PUT /api/admin/report', actor:2, status:204};

test('filter drafts, validation and cancellation keep the applied audit list in place', async () => {
    const {root, calls, find, buttons, form} = history(() => Response.json({items:[item], nextCursor:'abc'}));
    await tick();
    const actor = find(node => node.attributes['aria-label'] === '관리자 ID');
    actor.value = 'invalid';
    form.oninput();
    assert.match(root.textContent, /변경한 조건/);
    assert.equal(buttons('다음 페이지')[0].disabled, true);
    await form.trigger('submit', {preventDefault() {}});
    assert.equal(actor.focused, true);
    assert.equal(actor.attributes['aria-invalid'], 'true');
    assert.match(root.textContent, /HTTP 204/);
    await buttons('수정 취소')[0].onclick({preventDefault() {}});
    assert.equal(actor.value, '');
    assert.equal(buttons('다음 페이지')[0].disabled, false);
    assert.equal(calls.length, 1);
});

test('bottom pager retains the old page on failure and focuses the new summary on retry', async () => {
    let fail = true;
    const {root, find, buttons} = history(path => {
        if (!path.includes('cursor=')) return Response.json({items:Array(30).fill(item), nextCursor:'abc'});
        if (fail) return Response.json({message:'잠시 후 다시 시도하세요.'}, {status:503});
        return Response.json({items:[{...item, status:500}]});
    });
    await tick();
    assert.equal(buttons('다음 페이지').length, 2);
    await buttons('다음 페이지')[1].onclick({preventDefault() {}});
    assert.match(root.textContent, /조회 실패.*1페이지.*HTTP 204/);
    fail = false;
    await buttons('다시 시도')[0].onclick({preventDefault() {}});
    assert.match(root.textContent, /2페이지.*HTTP 500/);
    assert.equal(find(n => n.className?.includes('ops-audit-result')).focused, true);
});
