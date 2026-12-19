window.addEventListener('load', () => {
    const list = bindMemberList(document.getElementById('favoriteList'), {
        type: 'favorite',
        rowClass: 'list-group-item',
        rowHtml: ({number, image, href, name, email, button}) => `
            <span>
                <span>${number}</span>
                <img src="${image}" width="30vw" height="30vw" style="border-radius: 90px" alt="profile">
                <a href="${href}"><span>${name}</span></a>
                <span>${email}</span>
                ${button ? `<div class="float-right">${button}</div>` : ''}
            </span>`
    });
    list.open(document.querySelector('.container').dataset.boardId);
});
