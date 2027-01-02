import {createRoomApi} from './room-api.mjs?v=20261230-titles';
import {createClientTools} from './client-tools.mjs';
import {bindRoomDetails} from './room-details.mjs?v=20270102-review';
import {createChatPreviews} from './previews.mjs?v=20270102-links';
import {bindPolls} from './polls.mjs';

const api = createRoomApi(window);
const tools = createClientTools(window, api);
// The classic socket client subscribes before fetching its initial message history.
window.chatRoomTools = {...tools, previews: createChatPreviews(window, api.room), refreshMembers: bindRoomDetails(window, api, tools)};
bindPolls(window, api);
