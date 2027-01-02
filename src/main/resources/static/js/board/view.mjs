import {bindBoardGallery, boardReactionControl} from './common-actions.mjs';
import {bindDiscussion} from './discussion.mjs';
import {initBoardContent} from './content.mjs';
import {createBoardEditor} from './editor.mjs?v=20270102';

export function bindPost(env) {
    const {document, location} = env;
    const reaction = document.getElementById('detailReaction');
    if (!reaction) return;
    const {id, mine, author} = reaction.dataset;
    reaction.replaceWith(boardReactionControl(id, mine, author, env));
    initBoardContent(document.getElementById('content'), env);
    const source = document.getElementById('board-images');
    if (source) bindBoardGallery(document.querySelector('.main-image-wrapper'), id, JSON.parse(source.textContent), false, env);
    if (document.getElementById('edit')) {
        const editor = createBoardEditor({
            afterUpdate: () => location.reload(),
            afterDelete: data => location.replace('/member/detail?email=' + encodeURIComponent(data.email)),
        }, env);
        editor.bind(Number(id));
    }
}

if (typeof window !== 'undefined') {
    bindDiscussion();
    bindPost(window);
}
