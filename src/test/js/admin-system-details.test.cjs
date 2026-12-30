const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, run, tick} = require('./admin-fixture.cjs');

function setup(respond) {
    const ids = ['system-details', 'system-details-title', 'system-details-description',
        'system-details-close', 'system-details-controls', 'system-details-content'];
    const elements = Object.fromEntries(ids.map(id => [id, new Element()]));
    elements['system-details'].hidden = true;
    const calls = [];
    const document = {
        activeElement: new Element(),
        getElementById: id => elements[id],
        createElement: () => new Element(),
        createTextNode: text => ({textContent: text}),
        addEventListener() {}
    };
    const context = {document, URLSearchParams, AbortController,
        formatBytes: value => `${value}B`,
        fetch: async url => {
            calls.push(url);
            const body = respond(url);
            return {ok: body !== null, status: body === null ? 403 : 200, json: async () => body};
        }};
    run(context, 'core/client', 'admin/system-details');
    return {context, elements, calls};
}

test('disk card navigates folders and pages with bounded requests', async () => {
    const roots = [
        {id: 'project', label: '실행 프로젝트'},
        {id: 'filesystem', label: '파일시스템 루트 (/)'},
        {id: 'optional', label: '추가 설치 프로그램 (/opt)'}
    ];
    const app = setup(url => {
        const query = new URL(url, 'https://example.test').searchParams;
        return {disk: {roots, root: query.get('root'),
            path: query.get('path'), page: Number(query.get('page')), pageSize: 100,
            totalCount: query.get('path') ? 1 : 101,
            entries: [{name: 'folder', directory: true, sizeBytes: 0, modifiedAt: null}]}};
    });
    app.context.openSystemDetails('disk');
    await tick();
    const rows = app.elements['system-details-content'].children[0].children;
    rows[1].trigger('click');
    await tick();
    assert.match(app.calls[1], /path=folder/);
    const back = app.elements['system-details-controls'].children[1];
    back.trigger('click');
    await tick();
    const paging = app.elements['system-details-content'].children[1];
    paging.children[2].trigger('click');
    await tick();
    assert.match(app.calls[3], /page=1/);

    const selector = app.elements['system-details-controls'].children[0];
    assert.deepEqual(selector.children.map(option => option.value), ['project', 'filesystem', 'optional']);
    selector.value = 'filesystem';
    selector.trigger('change');
    await tick();
    assert.match(app.calls[4], /root=filesystem&path=&page=0$/);

    app.elements['system-details-content'].children[0].children[1].trigger('click');
    await tick();
    const filesystemSelector = app.elements['system-details-controls'].children[0];
    filesystemSelector.value = 'optional';
    filesystemSelector.trigger('change');
    await tick();
    assert.match(app.calls[6], /root=optional&path=&page=0$/);
});

test('disk roots remain selectable when a folder cannot be listed', async () => {
    const roots = [{id: 'project', label: '실행 프로젝트'}, {id: 'filesystem', label: '파일시스템 루트 (/)'}];
    const app = setup(url => {
        const query = new URL(url, 'https://example.test').searchParams;
        if (query.get('path') === 'unavailable') return null;
        return {disk: {roots, root: query.get('root'), path: '', page: 0, pageSize: 100, totalCount: 1,
            entries: [{name: 'unavailable', directory: true, sizeBytes: 0, modifiedAt: null}]}};
    });
    app.context.openSystemDetails('disk');
    await tick();
    app.elements['system-details-content'].children[0].children[1].trigger('click');
    await tick();
    assert.match(app.elements['system-details-content'].children[0].textContent, /불러오지 못했습니다/);

    const selector = app.elements['system-details-controls'].children[0];
    selector.value = 'filesystem';
    selector.trigger('change');
    await tick();
    assert.match(app.calls[2], /root=filesystem&path=&page=0$/);
    assert.equal(app.elements['system-details-controls'].children[0].value, 'filesystem');
});
