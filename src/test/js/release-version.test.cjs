const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {runInNewContext} = require('node:vm');
const {TemplateElement} = require('./template-fixture.cjs');

const source = readFileSync('src/main/resources/static/js/core/version.js', 'utf8');
const clientHeader = 'X-Study-Client-Version';

function page(...versions) {
    const location = new URL('https://example.test/board/main');
    let reloads = 0;
    location.reload = () => reloads++;
    const requests = [];
    const body = new TemplateElement('body');
    const document = Object.assign(new EventTarget(), {
        body, baseURI: location.href, currentScript: {dataset: {version: '9'}},
        createElement: tag => new TemplateElement(tag),
        querySelector: selector => body.querySelector(selector),
        getElementById: id => body.querySelector('#' + id)
    });
    class XMLHttpRequest extends EventTarget {
        headers = new Headers();
        open(method, url) { this.url = new URL(url, location).href; }
        setRequestHeader(key, value) { this.headers.append(key, value); }
        getResponseHeader(key) { return this.responseHeaders.get(key); }
        send() {
            this.responseURL = this.url;
            this.status = 200;
            this.responseHeaders = new Headers({'X-Study-Version': versions.shift()});
            this.dispatchEvent(new Event('load'));
            this.dispatchEvent(new Event('loadend'));
        }
    }
    const window = {
        document, location, XMLHttpRequest, Request, Response, Headers, URL, AbortController, AbortSignal, addEventListener() {},
        async fetch(input, init) {
            const request = new Request(input instanceof Request ? input : new URL(input, location), init);
            requests.push(request);
            const headers = {'X-Study-Version': versions.shift()};
            const response = new Response(null, {status: request.method === 'POST' ? 460 : 200, headers});
            return Object.defineProperty(response, 'url', {value: request.url});
        }
    };
    window.window = window;
    runInNewContext(source, window);
    const notices = () => body.querySelectorAll('#study-update-notice');
    function click(label) {
        const button = notices()[0].querySelectorAll('button').find(node => node.textContent === label);
        assert.ok(button, label);
        button.dispatchEvent(new Event('click'));
        button.onclick?.();
    }
    return {window, requests, notices, click, reloads: () => reloads};
}

test('only a newer numeric version from this origin prompts an update', async () => {
    const {window, requests, notices} = page('8', '9', '1e2', '1000000000000000', '10');
    for (let i = 0; i < 4; i++) await window.fetch('/api/list');
    await window.fetch('https://external.test/api/list');
    assert.equal(notices().length, 0);
    assert.equal(requests[0].headers.get(clientHeader), '9');
    assert.equal(requests.at(-1).headers.has(clientHeader), false);
});

test('a newer release on an error response preserves the write and offers one manual reload', async () => {
    const {window, requests, notices, click, reloads} = page('10', '10');
    const request = new Request('https://example.test/api/save', {
        method: 'POST', headers: {'X-Study-CSRF': 'token'}, body: 'draft'
    });
    assert.equal((await window.fetch(request)).status, 460);
    assert.equal(notices().length, 1);
    assert.equal(requests.length, 1);
    assert.equal(requests[0].headers.get(clientHeader), '9');
    assert.equal(requests[0].headers.get('X-Study-CSRF'), 'token');
    assert.equal(await requests[0].text(), 'draft');
    await window.fetch('/api/list');
    assert.equal(notices().length, 1);
    assert.equal(notices()[0].getAttribute('role'), 'status');
    assert.equal(reloads(), 0);
    click('새로고침');
    assert.equal(reloads(), 1);
});

test('XHR scopes the version to local uploads and the notice can be dismissed', () => {
    const {window, notices, click, reloads} = page('10', '10');
    function upload(url) {
        const xhr = new window.XMLHttpRequest();
        xhr.open('POST', url);
        xhr.send();
        return xhr.headers;
    }
    assert.equal(upload('https://external.test/upload').has(clientHeader), false);
    assert.equal(notices().length, 0);
    assert.equal(upload('/api/admin/files').get(clientHeader), '9');
    click('나중에');
    assert.ok(!notices().length || notices()[0].hidden);
    assert.equal(reloads(), 0);
});

test('refresh after a form error navigates to the GET page without resubmitting', async () => {
    const {window, click, reloads} = page('10');
    const target = '/member/register/verify';
    window.location.pathname = target + '/send';
    let destination;
    window.location.replace = url => { destination = url; };
    window.document.querySelector = selector => selector === 'main[data-refresh-url]'
        ? {dataset: {refreshUrl: target}} : null;
    await window.StudyVersion.check();
    click('새로고침');
    assert.equal(destination, target);
    assert.equal(reloads(), 0);
});

test('concurrent version checks share a single uncached HEAD request', async () => {
    const {window, requests, notices} = page('10');
    await Promise.all([window.StudyVersion.check(), window.StudyVersion.check()]);
    assert.equal(requests.length, 1);
    const [request] = requests;
    assert.equal(request.method, 'HEAD');
    assert.equal(new URL(request.url).pathname, '/js/core/version.js');
    assert.equal(request.cache, 'no-store');
    assert.equal(notices().length, 1);
});

test('reconnecting a live channel after a recent API response skips the extra probe', async () => {
    const {window, requests} = page('9');
    await window.fetch('/api/notification/count/unread');
    await window.StudyVersion.check();
    assert.equal(requests.length, 1);
});
