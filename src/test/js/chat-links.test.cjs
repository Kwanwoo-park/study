const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const source = readFileSync(join(__dirname, '../../main/resources/static/js/chat/message-view.js'), 'utf8');
const context = {URL};
vm.runInNewContext(source, context);
const links = text => Array.from(context.chatWebLinks(text), hit => [hit.label, hit.url.href]);

test('chat URLs keep query strings, fragments and balanced parentheses', () => {
    assert.deepEqual(links('자료 (https://example.test/wiki/A_(B)).\nWWW.example.test/path?q=1&x=2#here!'), [
        ['https://example.test/wiki/A_(B)', 'https://example.test/wiki/A_(B)'],
        ['WWW.example.test/path?q=1&x=2#here', 'https://www.example.test/path?q=1&x=2#here'],
    ]);
    const korean = 'http://example.test/한글?name=문서';
    assert.deepEqual(links('“' + korean + '”'), [[korean, encodeURI(korean)]]);
});

test('plain text, other schemes, credentials and malformed URLs are not clickable', () => {
    for (const input of [
        '안녕하세요', 'javascript:alert(1)', 'file:///tmp/note', 'data:text/html,hi', 'ftp://www.example.test',
        'https://user@example.test', 'https://@example.test', 'https:///invalid', 'http://',
        'mail@www.example.test', 'www.', 'https://example.test:99999', 'https://example.test\\other',
        'https://example.test/\u202Eevil', '<img src=x onerror=alert(1)>',
    ]) assert.deepEqual(links(input), [], input);
});
