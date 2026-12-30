import {createRoomApi} from './room-api.mjs?v=20261230-titles';
import {createClientTools} from './client-tools.mjs';
import {bindRoomDetails} from './room-details.mjs?v=20261230-refresh';
import {createChatPreviews} from './previews.mjs';
import {bindPolls} from './polls.mjs';

const api = createRoomApi(window);
const tools = createClientTools(window, api);
// The classic socket client subscribes before fetching its initial message history.
window.chatRoomTools = {...tools, previews: createChatPreviews(window), refreshMembers: bindRoomDetails(window, api, tools)};
bindPolls(window, api);
