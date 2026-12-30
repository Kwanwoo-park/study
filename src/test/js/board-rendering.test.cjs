const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {installTemplates, TemplateElement} = require('./template-fixture.cjs');
const {createCommentPanel} = require('../../main/resources/static/js/comment/panel.mjs');
const {bindCard, feedCard} = require('../../main/resources/static/js/board/card.mjs');

function page() {
    const document = {createElement: tag => new TemplateElement(tag), addEventListener() {}};
    installTemplates(document);
    const env = vm.createContext({document, URLSearchParams, AbortController, alert: assert.fail,
        preloadAdjacentImages() {}, animateImageSwipe: () => false, initImageSwipe() {}});
    env.window = env;
    for (const file of ['core/client', 'core/ui']) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js', file + '.js'), 'utf8'), env);
    }
    return env;
}

const author = {id: 6, email: 'author+test@example.test', name: '<b>A</b>', acceptsSupport: true};
const board = {id: 15, member: author, price: 2300, preview: '미리 보기', photoCount: 2,
    registerTime: '2026-12-10', content: '<script>example</script>', img: [{imgSrc: '/1.jpg'}, {imgSrc: '/2.jpg'}]};

test('a locked card only displays its header and checkout preview', () => {
    const post = feedCard({}, {...board, locked: true}, page());
    assert.equal(post.children.length, 2);
    assert.equal(post.querySelector('.post-paywall').href, '/board/view?id=15');
    assert.equal(post.querySelector('.report-button').href, '/report?targetType=BOARD&targetId=15');
    assert.equal(post.querySelector('strong').textContent, author.name);
    assert.match(post.textContent, /미리 보기/);
    assert.ok(!post.textContent.includes(board.content));
    assert.equal(post.querySelector('.board-gallery'), null);
    assert.equal(post.querySelector('[data-comments]'), null);
});

test('a locked profile post can be reported without exposing the paid content', () => {
    const env = page();
    const post = env.StudyUI.clone('profile-post-template');
    const returnUrl = '/member/search/detail?email=author%2Btest%40example.test#posts';
    bindCard(post, {...board, locked: true}, {email: 'reader'}, {env, modal: true, returnUrl});
    const report = post.querySelector('.report-button');
    assert.equal(report.href, '/report?targetType=BOARD&targetId=15&returnUrl=' + encodeURIComponent(returnUrl));
    assert.equal(post.querySelector('.post-paywall').href, '/board/view?id=15');
    assert.equal(post.querySelector('.post-paywall').querySelector('.report-button'), null);
    assert.equal(post.querySelector('[data-gallery]'), null);
    assert.equal(post.querySelector('#modalContent'), null);
    assert.equal(post.querySelector('.editDiv'), null);
});

test('paid cards bind per-post controls, swipe boundaries and author-only labels independently', () => {
    const env = page();
    const post = feedCard({email: 'reader', bookmarkedIds: [15], like_count: {15: 3}, comment_count: {15: 4}}, board, env);
    assert.equal(post.querySelector('[data-profile]').href, '/member/search/detail?email=author%2Btest%40example.test');
    assert.equal(post.querySelector('.report-button').href, '/report?targetType=BOARD&targetId=15');
    assert.equal(post.querySelector('pre').textContent, board.content);
    assert.equal(post.querySelector('script'), null);
    assert.match(post.textContent, /구매 완료/);
    assert.doesNotMatch(post.textContent, /판매 중/);
    assert.equal(post.querySelector('[data-price]').textContent, '2,300원');
    assert.equal(post.querySelector('.board-bookmark-icon').dataset.saved, 'true');
    assert.equal(post.querySelector('#like_cnt15').textContent, '3');
    assert.equal(post.querySelector('#comment_cnt15').textContent, '4');
    assert.equal(post.querySelector('#left15').disabled, true);
    post.querySelector('#right15').dispatchEvent(new Event('click'));
    assert.equal(post.querySelector('#main_img15').src, '/2.jpg');
    assert.equal(post.querySelector('#imageCounter15').textContent, '2 / 2');
    assert.equal(post.querySelector('#right15').disabled, true);
    const mine = feedCard({email: author.email}, {...board, img: []}, env);
    assert.match(mine.textContent, /판매 중/);
    assert.equal(mine.querySelector('.report-button'), null);
    assert.equal(mine.querySelector('[data-support]'), null);
    assert.equal(mine.querySelector('.board-gallery'), null);
});

test('mixed galleries skip video image preloads, use inline controls and release playback on navigation', () => {
    const env = page();
    const src = '/api/boardImg/video/15/4.mp4';
    let adjacent;
    env.preloadAdjacentImages = list => { adjacent = list; };
    const post = feedCard({email: 'reader'}, {...board, img: [{imgSrc: src}, ...board.img]}, env);
    const player = post.querySelector('video');
    assert.ok(player.controls && player.playsInline && !player.autoplay);
    assert.equal(player.src, src);
    assert.equal(player.preload, 'none');
    assert.equal(post.querySelector('#main_img15').hidden, true);
    assert.ok(!adjacent.includes(src));
    assert.equal(env.StudyUI.mediaThumbnail(src).src, '/img/board-video.svg');
    let paused = false;
    player.pause = () => { paused = true; };
    player.load = () => {};
    post.querySelector('#right15').dispatchEvent(new Event('click'));
    assert.equal(paused, true);
    assert.equal(player.src, undefined);
    assert.equal(post.querySelector('video'), null);
    assert.equal(post.querySelector('#main_img15').src, '/1.jpg');
    post.querySelector('#left15').dispatchEvent(new Event('click'));
    assert.equal(post.querySelector('video').src, src);
});

test('comments and replies bind text, mentions, edit permissions and return URLs from the same panel', async () => {
    const env = page();
    const list = new TemplateElement('ul');
    const events = {};
    list.addEventListener = (name, listener) => { events[name] = listener; };
    const panel = createCommentPanel({list, input: new TemplateElement('textarea'),
        submit: new TemplateElement('button'), cancel: new TemplateElement('button')}, env);
    const reader = {name: 'Reader', email: 'reader@example.test'};
    const comment = {id: 42, member: author, comments: 'x <img> & y', replyCount: 1};
    const reply = {id: 43, member: reader, commentMember: author, reply: '<b>내 답글</b>'};
    env.fetch = async url => ({ok: true, json: async () => ({result: 10, member: reader.email, totalCount: 1,
        nextCursor: 0, list: [url.startsWith('/api/reply/') ? reply : comment]})});
    await panel.open(15, '/board/main#recent');
    const row = list.firstElementChild;
    assert.equal(row.querySelector('.comment-modal-text').textContent, comment.comments);
    assert.equal(row.querySelector('.comment-modal-edit'), null);
    const report = new URL(row.querySelector('.comment-modal-report-link').href, 'https://example.test');
    assert.equal(report.searchParams.get('returnUrl'), '/board/main#recent');
    events.click({target: row.querySelector('[data-comment-action="replies"]')});
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(row.querySelector('[data-mention]').textContent, '@' + author.name);
    assert.equal(row.querySelector('[data-reply-text]').textContent, reply.reply);
    assert.equal(row.querySelector('textarea').defaultValue, reply.reply);
    panel.close();
    assert.equal(list.children.length, 0);
});

test('a short comment modal retries an initial failure and pages without scrolling', async () => {
    const env = page();
    const list = new TemplateElement('ul');
    const panel = createCommentPanel({list, input: new TemplateElement('textarea'),
        submit: new TemplateElement('button'), cancel: new TemplateElement('button')}, env);
    const urls = [];
    env.fetch = async url => {
        urls.push(url);
        if (urls.length === 1) throw new Error('temporary');
        const id = urls.length === 2 ? 2 : 1;
        return {ok: true, json: async () => ({result: 10, totalCount: 2, nextCursor: id === 2 ? 2 : 0,
            list: [{id, member: author, comments: '댓글 ' + id, replyCount: 0}]})};
    };
    await panel.open(15);
    for (const label of ['댓글 다시 불러오기', '댓글 더 보기']) {
        const button = list.querySelector('.page-more').querySelector('button');
        assert.equal(button.textContent, label);
        button.dispatchEvent(new Event('click'));
        await new Promise(setImmediate);
    }
    assert.deepEqual(urls, [0, 0, 1].map(cursor => '/api/comment/list?id=15&cursor=' + cursor + '&limit=10'));
    assert.equal(list.querySelector('.page-more'), null);
    assert.deepEqual(list.children.map(row => row.querySelector('pre').textContent), ['댓글 2', '댓글 1']);
});
