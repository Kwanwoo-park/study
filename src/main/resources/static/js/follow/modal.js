(function (global) {
    function initFollowModal(type) {
        const key = type + 'Modal';
        const modal = document.getElementById(key);
        const list = bindMemberList(document.getElementById(key + 'Body'), {
            type, modal: true,
            rowClass: type + '-modal-item',
            rowHtml: ({image, href, name, email, button}) => `
                <div class="${type}-modal-profile-row">
                    <img src="${image}" class="${type}-modal-profile-img" alt="profile">
                    <div class="${type}-modal-profile-info">
                        <a class="${type}-modal-profile-link" href="${href}">${name}</a>
                        <span class="${type}-modal-email">${email}</span>
                    </div>
                    ${button ? `<div class="${type}-modal-actions">${button}</div>` : ''}
                </div>`
        });

        function open(memberEmail, push = true) {
            if (push) {
                const url = '/follow/' + type + '?email=' + encodeURIComponent(memberEmail);
                history.pushState({[key]: true, memberEmail}, '', url);
            }
            modal.classList.remove('hidden');
            document.body.classList.add(type + '-modal-open');
            return list.open(memberEmail);
        }

        function close(fromPopState = false) {
            modal.classList.add('hidden');
            document.body.classList.remove(type + '-modal-open');
            list.close();
            if (!fromPopState && history.state?.[key]) history.back();
        }

        document.getElementById(key + 'Overlay').addEventListener('click', () => close());
        document.getElementById(key + 'Close').addEventListener('click', () => close());
        window.addEventListener('popstate', event => {
            if (event.state?.[key]) open(event.state.memberEmail, false);
            else if (list.opened) close(true);
        });
        return {open, close};
    }

    global.initFollowerModal = () => {
        const modal = initFollowModal('follower');
        global.openFollowerModal = modal.open;
        global.closeFollowerModal = modal.close;
    };
    global.initFollowingModal = () => {
        const modal = initFollowModal('following');
        global.openFollowingModal = modal.open;
        global.closeFollowingModal = modal.close;
    };
})(window);
