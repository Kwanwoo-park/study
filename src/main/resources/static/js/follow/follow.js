window.addEventListener('load', () => {
    const {mode, targetEmail} = document.querySelector('.container').dataset;
    const list = bindMemberList(document.getElementById('followList'), {
        type: mode,
        rowClass: 'list-group-item follow-list-item',
        rowHtml: ({number, image, href, name, email, button}) => `
            <div class="follow-list-row">
                <span class="follow-list-index">${number}</span>
                <img src="${image}" class="follow-list-profile-img" alt="profile">
                <div class="follow-list-profile-info">
                    <a class="follow-list-name" href="${href}">${name}</a>
                    <span class="follow-list-email">${email}</span>
                </div>
                ${button ? `<div class="follow-list-actions">${button}</div>` : ''}
            </div>`
    });
    list.open(targetEmail);
});
