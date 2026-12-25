(() => {
    'use strict';
    const main = document.getElementById('paymentContent');
    const notice = document.getElementById('paymentNotice');
    const params = new URLSearchParams(location.search);
    const base = '/account/payments';
    const won = amount => Number(amount).toLocaleString('ko-KR') + '원';
    const date = value => String(value).slice(0, 16).replace('T', ' ');
    const page = Math.max(0, Number.parseInt(params.get('page'), 10) || 0);
    const room = params.get('room');
    const meeting = params.get('meeting');
    const tab = params.has('support') ? 'send' : room || params.has('bill') ? 'splits' : params.get('tab') || 'received';
    let options;

    function el(tag, cls, ...children) {
        const node = document.createElement(tag);
        if (cls) node.className = cls;
        node.append(...children.filter(item => item != null));
        return node;
    }
    const caption = text => el('p', '', text);
    const row = (...items) => el('div', 'payment-row', ...items);
    const box = (title, ...items) => el('section', 'payment-box', el('h2', '', title), ...items);
    function link(text, href) {
        const a = el('a', '', text);
        a.href = href;
        return a;
    }
    function button(label, handler, mainAction = false) {
        const b = el('button', 'payment-btn' + (mainAction ? ' pay-primary' : ''), label);
        b.type = 'button';
        if (handler) b.addEventListener('click', handler);
        return b;
    }
    function field(label, control) {
        return el('label', '', label, control);
    }
    function input(placeholder, length, numeric = false) {
        const control = el('input', numeric ? 'pay-number' : '');
        control.type = 'text';
        control.maxLength = length;
        control.placeholder = placeholder;
        control.autocomplete = 'off';
        if (numeric) control.inputMode = 'numeric';
        return control;
    }
    function amountOf(input) {
        return /^[0-9]+$/.test(input.value) ? Number(input.value) : 0;
    }

    async function api(path, body) {
        const config = {cache: 'no-store'};
        if (body) {
            config.method = 'POST';
            config.headers = {'Content-Type': 'application/json', 'X-XSRF-TOKEN': options.token};
            config.body = JSON.stringify(body);
        }
        let response;
        let data;
        try {
            response = await fetch('/api/payments/' + path, config);
            data = await response.json();
        } catch {
            throw new Error(body ? '처리 결과를 확인하지 못했어요. 내역을 확인하거나 같은 내용으로 다시 시도해 주세요.'
                : '화면을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.');
        }
        if (!response.ok) {
            if (response.status === 429) throw new Error(data.message || '요청이 많습니다. 잠시 후 다시 시도해 주세요.');
            throw new Error(data.message || '요청을 처리하지 못했어요. 새로고침 후 다시 확인해 주세요.');
        }
        return data;
    }

    // A lost receipt can be retried after reload without persisting the form fields.
    async function keyedRequest(path, body) {
        let pending;
        try {
            pending = await window.AccountMoves.reserve(main.dataset.owner, path, [body]);
        } catch {
            throw new Error('요청 번호를 저장할 수 없어 전송하지 않았어요. 브라우저의 사이트 데이터 설정을 확인해 주세요.');
        }
        const result = await api(path, {...body, requestKey: pending.operationKey});
        await pending.confirm();
        return result;
    }

    function submit(panel, label, confirmText, action, primary = true) {
        const feedback = el('p', 'payment-feedback');
        feedback.setAttribute('role', 'status');
        const send = button(label, async () => {
            if (send.disabled || panel.getAttribute('aria-busy') === 'true') return;
            if (confirmText && !window.confirm(confirmText())) return;
            const controls = Array.from(panel.querySelectorAll('button, select, input')).filter(c => !c.disabled);
            panel.setAttribute('aria-busy', 'true');
            controls.forEach(c => c.disabled = true);
            feedback.className = 'payment-feedback';
            feedback.textContent = '처리 중입니다.';
            try {
                await action();
            } catch (error) {
                feedback.className = 'payment-feedback pay-error';
                feedback.textContent = error.message;
                controls.forEach(c => c.disabled = false);
            } finally {
                panel.setAttribute('aria-busy', 'false');
            }
        }, primary);
        panel.append(send, feedback);
        return send;
    }

    function accountSelect(panel, label, selected) {
        if (!options.accounts.length) {
            panel.append(caption('사용할 수 있는 입출금 계좌가 필요해요.'), link('계좌 만들기 →', '/account'));
            return null;
        }
        const select = el('select');
        options.accounts.forEach(a => {
            const item = el('option', '', '끝자리 ' + a.account.slice(-4) + ' · ' + won(a.amount) + ' · ' + a.name);
            item.value = a.account;
            select.append(item);
        });
        if (selected && options.accounts.some(a => a.account === selected)) select.value = selected;
        panel.append(field(label, select));
        return select;
    }

    function debit(panel, recipient, amount, label, perform) {
        const account = accountSelect(panel, '출금 계좌');
        if (!account) return () => {};
        const balance = caption('');
        panel.append(balance, caption('상대방 계좌에 즉시 입금되며 결제 후에는 취소할 수 없어요.'));
        const send = submit(panel, label, () => recipient + '님에게 ' + won(amount()) + '을 보낼까요?\n출금 계좌 끝자리 ' +
            account.value.slice(-4) + ' · 결제 후 취소할 수 없어요.', () => perform(account.value));
        const update = () => {
            const value = amount();
            const remaining = options.accounts[account.selectedIndex].amount - value;
            const valid = value > 0 && value <= 1000000;
            send.disabled = !valid || remaining < 0;
            send.textContent = valid ? won(value) + ' ' + label : label;
            balance.className = send.disabled ? 'pay-error' : '';
            balance.textContent = !valid ? '1원부터 100만 원까지 정수로 입력해 주세요.' :
                remaining < 0 ? '잔액이 ' + won(-remaining) + ' 부족해요.' : '결제 후 잔액 ' + won(remaining);
        };
        account.addEventListener('change', update);
        update();
        return update;
    }

    function settings() {
        const enabled = Boolean(options.supportAccount);
        const panel = box('후원받기 ' + (enabled ? '켜짐' : '꺼짐'),
            caption('내 프로필과 게시글을 볼 수 있는 회원에게 후원 버튼이 표시돼요. 후원 화면에는 내 계좌번호가 표시되지 않아요.'));
        const select = accountSelect(panel, '후원받을 입출금 계좌', options.supportAccount);
        const save = async enabled => {
            await api('settings', {enabled, account: enabled ? select.value : null});
            location.reload();
        };
        if (select) submit(panel, enabled ? '받을 계좌 변경' : '후원받기 켜기', null, () => save(true));
        if (enabled) submit(panel, '후원받기 끄기', () => '새 후원을 받지 않도록 설정할까요?', () => save(false), false);
        main.append(panel);
    }

    async function support() {
        const id = params.get('support');
        const board = params.get('board');
        const query = new URLSearchParams({id});
        if (board) query.set('board', board);
        const author = await api('author?' + query);
        const amount = input('직접 입력', 7, true);
        amount.value = '1000';
        const presets = el('div', 'payment-actions');
        const message = input('응원의 말을 남겨 보세요', 80);
        const panel = box(author.name + '님 후원하기', caption('메시지는 보낸 분과 받는 분의 후원 내역에만 표시돼요.'),
            presets, field('후원 금액 (원)', amount), field('메시지 (선택, 최대 80자)', message));
        const update = debit(panel, author.name, () => amountOf(amount), '후원하기', async account => {
            const result = await keyedRequest('support', {recipient: author.id, board: board ? Number(board) : null, account,
                amount: amountOf(amount), message: message.value.trim()});
            const done = box(result.repeated ? '이미 처리한 후원이에요' : '후원을 보냈어요',
                el('strong', 'pay-number', author.name + '님에게 ' + won(amountOf(amount))),
                link('보낸 후원 내역 →', base + '?tab=sent'));
            if (board) done.append(link('게시글로 돌아가기', '/board/view?id=' + encodeURIComponent(board)));
            main.replaceChildren(done);
        });
        amount.addEventListener('input', update);
        [100, 500, 1000].forEach(n => presets.append(button(won(n), () => { amount.value = String(n); update(); })));
        presets.append(button('직접 입력', () => { amount.value = ''; amount.focus(); update(); }));
        main.append(panel);
    }

    function pager(panel, more) {
        if (!page && !more) return;
        const nav = row();
        const to = number => {
            const q = new URLSearchParams(params);
            q.set('page', number);
            return base + '?' + q;
        };
        if (page > 0) nav.append(link('← 이전', to(page - 1)));
        nav.append(caption((page + 1) + ' 페이지'));
        if (more) nav.append(link('다음 →', to(page + 1)));
        panel.append(nav);
    }

    async function history() {
        const received = tab !== 'sent';
        const data = await api('support?received=' + received + '&page=' + page);
        const panel = box(received ? '받은 후원' : '보낸 후원');
        if (received) panel.append(link(options.supportAccount ? '후원 계좌 관리 →' : '후원받기 켜기 →', base + '?tab=settings'));
        if (!data.items.length) panel.append(caption(received ? '받은 후원이 없어요.' : '후원받기를 켠 작성자의 글이나 프로필에서 후원할 수 있어요.'));
        const list = el('div', 'payment-list');
        for (const item of data.items) {
            list.append(el('article', '', row(el('strong', '', item.name), el('strong', '', (received ? '+' : '−') + won(item.amount))),
                item.message ? el('p', 'pay-message', item.message) : null, caption(date(item.at) + ' · 거래 #' + item.transactionId)));
        }
        panel.append(list);
        pager(panel, data.more);
        main.append(panel);
    }

    const billLink = id => base + '?bill=' + id;
    const roomLink = room => base + '?room=' + encodeURIComponent(room);
    function billStatus(b) {
        if (b.paid) return b.mine ? '정산 완료' : '납부 완료';
        if (b.closed) return '마감';
        return b.mine ? '정산 중' : '납부 대기';
    }

    async function newBill() {
        const query = new URLSearchParams({room});
        if (meeting) query.set('meeting', meeting);
        const data = await api('room?' + query);
        main.append(row(link('← 채팅방으로', '/chat/chatRoom?roomId=' + encodeURIComponent(room)),
            link('전체 정산 내역', base + '?tab=splits')));
        const panel = box(data.name + ' · 정산 요청');
        main.append(panel);
        if (!data.members.length) {
            panel.append(caption('비용을 함께 나눌 다른 참여자가 필요해요.'));
            return;
        }
        const title = input('예) 스터디룸 이용료', 60);
        const total = input('0', 8, true);
        title.value = (data.meeting || '').slice(0, 60);
        const participants = el('fieldset', '', el('legend', '', '함께 나눌 사람 · 본인은 자동 포함'));
        const boxes = data.members.map(member => {
            const check = el('input');
            check.type = 'checkbox';
            check.checked = data.meeting ? member.attending : true;
            const duplicate = data.members.some(m => m.id !== member.id && m.name === member.name);
            participants.append(el('label', 'pay-choice', check, member.name + (duplicate ? ' #' + member.id : ''),
                member.attending ? el('span', '', '참석') : null));
            return check;
        });
        const summary = el('div', 'payment-total');
        summary.setAttribute('aria-live', 'polite');
        const actions = el('div', 'payment-actions');
        if (data.meeting) panel.append(caption('참석한다고 응답한 회원을 미리 선택했어요. 실제 참석자에 맞게 변경해 주세요.'));
        panel.append(field('정산 제목', title), field('내가 먼저 낸 총액 (원)', total), actions, participants, summary);
        const select = accountSelect(panel, '정산받을 입출금 계좌');
        if (!select) return;
        panel.append(caption('나누고 남은 금액은 내가 부담해요. 각 참여자가 직접 승인해야 납부됩니다. 요청한 뒤에는 금액과 명단을 바꿀 수 없어요.'));
        const selected = () => data.members.filter((_, i) => boxes[i].checked);
        const each = () => Math.floor(amountOf(total) / (selected().length + 1));
        const start = submit(panel, '정산 요청하기', () => selected().length + '명에게 각각 ' + won(each()) + '을 요청할까요?',
            async () => {
                const result = await keyedRequest('splits', {room, meeting: meeting ? Number(meeting) : null, title: title.value.trim(),
                    total: amountOf(total), account: select.value, members: selected().map(m => m.id).sort((a, b) => a - b)});
                location.href = billLink(result.id);
            });
        const refresh = () => {
            const count = selected().length;
            const sum = amountOf(total);
            const valid = count > 0 && count <= 50 && sum >= count + 1 && sum <= 1000000 * (count + 1);
            start.disabled = !valid || !title.value.trim();
            if (!valid) {
                summary.replaceChildren(caption(!count || count > 50 ? '나를 제외하고 1~50명을 선택해 주세요.' :
                    '본인 포함 ' + (count + 1) + '명 · 총액을 ' + won(count + 1) + '에서 ' + won(1000000 * (count + 1)) + ' 사이로 입력해 주세요.'));
                return;
            }
            const share = each();
            summary.replaceChildren(caption('본인 포함 ' + (count + 1) + '명'), row('1인당 요청액', el('strong', '', won(share))),
                row('내 부담', won(sum - count * share)), row('받을 금액', won(count * share)));
        };
        actions.append(button('전체 선택', () => { boxes.forEach(b => b.checked = true); refresh(); }),
            button('선택 해제', () => { boxes.forEach(b => b.checked = false); refresh(); }));
        boxes.forEach(b => b.addEventListener('change', refresh));
        [title, total].forEach(t => t.addEventListener('input', refresh));
        refresh();
    }

    async function bills() {
        if (room) await newBill();
        const query = new URLSearchParams({page});
        if (room) query.set('room', room);
        const data = await api('splits?' + query);
        const panel = box(room ? '이 방의 내 정산' : '내 정산 내역');
        if (!room) panel.append(link('채팅방에서 정산 시작하기 →', '/chat/chatList'));
        if (!data.items.length) panel.append(caption('표시할 정산 요청이 없어요.'));
        const list = el('div', 'payment-list');
        for (const b of data.items) {
            const a = link('', billLink(b.id));
            a.append(row(el('strong', '', b.title), el('strong', '', billStatus(b))),
                caption(date(b.createdAt) + ' · ' + (b.mine ? '내 요청' : b.owner + '님의 요청') + ' · 1인당 ' + won(b.amount)));
            list.append(a);
        }
        panel.append(list);
        pager(panel, data.more);
        main.append(panel);
    }

    async function detail(id) {
        const path = 'splits/' + encodeURIComponent(id);
        const b = await api(path);
        const panel = box(b.title, caption(b.owner + '님의 요청 · ' + date(b.createdAt)),
            el('div', 'payment-total', caption(billStatus(b)), row(b.mine ? '1인당 요청액' : '내 몫', el('strong', '', won(b.amount))),
                row('전체 비용', won(b.total) + ' · ' + b.headcount + '명')));
        if (b.mine) {
            const paid = b.participants.filter(p => p.paid).length;
            const list = el('div', 'payment-list');
            b.participants.forEach(p => list.append(row(p.name, el('strong', '',
                p.paid ? '납부 완료' : !p.active ? '채팅방 나감' : b.closed ? '마감' : '미납'))));
            panel.append(row('내 부담', won(b.ownShare)), row('받은 금액', won(paid * b.amount) + ' · ' + paid + '/' + b.participants.length + '명'), list);
            if (!b.paid && !b.closed) {
                if (b.canRemind) submit(panel, '미납자에게 알림 보내기', () => '아직 납부하지 않은 참여자에게 알릴까요?', async () => {
                    const res = await api(path + '/remind', {});
                    await detail(id);
                    notice.textContent = res.count + '명에게 알림을 보냈어요.';
                }, false);
                panel.append(caption('미납 알림은 하루 한 번 보낼 수 있어요. 마감해도 이미 납부한 금액은 유지됩니다.'));
                submit(panel, '남은 요청 마감하기', () => '추가 납부를 중지할까요? 이미 받은 금액은 유지돼요.', async () => {
                    await api(path + '/close', {});
                    location.reload();
                }, false);
            }
        } else if (!b.paid && !b.closed) {
            debit(panel, b.owner, () => b.amount, '납부하기', async account => {
                await api('pay', {bill: b.id, account, expectedAmount: b.amount});
                location.reload();
            });
        }
        main.replaceChildren(panel, row(link('← 이 방의 정산', roomLink(b.room)),
            link('채팅방으로', '/chat/chatRoom?roomId=' + encodeURIComponent(b.room))));
    }

    async function init() {
        try {
            document.querySelector('[data-tab="' + (['received','sent','splits','settings'].includes(tab) ? tab : 'sent') + '"]')
                ?.setAttribute('aria-current', 'page');
            options = await api('options');
            if (tab === 'send') await support();
            else if (tab === 'settings') settings();
            else if (params.has('bill')) await detail(params.get('bill'));
            else if (tab === 'splits') await bills();
            else await history();
            notice.textContent = '';
        } catch (error) {
            notice.className = 'pay-error';
            notice.textContent = error.message;
            notice.append(' ', link('다시 시도', location.href));
        } finally {
            main.setAttribute('aria-busy', 'false');
        }
    }
    init();
})();
