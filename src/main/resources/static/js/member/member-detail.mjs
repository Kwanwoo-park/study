import {toggleMemberFollow} from '../follow/actions.mjs';

const btn = document.querySelector("#follow");
const chatting = document.querySelector("#chatting");
const chatMemberDetailBack = document.getElementById('chatMemberDetailBack');
const email = document.querySelector('.container').dataset.memberEmail;

if (chatMemberDetailBack) {
    chatMemberDetailBack.addEventListener('click', () => {
        if (window.history.length > 1) {
            window.history.back();
            return;
        }
        window.location.href = '/chat/chatList';
    });
}

if (btn) {
    btn.dataset.email = email;
    btn.addEventListener('click', async () => {
        if (await toggleMemberFollow(btn)) window.location.reload();
    });
}

if (chatting) {
    chatting.addEventListener('click', async () => {
        try {
            const {room} = await StudyClient.json('/api/chat/create', {
                method: 'POST', jsonBody: {email}, credentials: 'include',
            });
            window.location.href = '/chat/chatRoom?roomId=' + encodeURIComponent(room.roomId);
        } catch {
            alert('다시 시도하여주십시오');
        }
    });
}
