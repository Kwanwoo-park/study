import {createRoomApi} from './room-api.mjs';
import {createClientTools} from './client-tools.mjs';
import {bindRoomDetails} from './room-details.mjs';
import {createChatPreviews} from './previews.mjs';
import {bindPolls} from './polls.mjs';

const api = createRoomApi(window);
const tools = createClientTools(window, api);
// The classic socket client subscribes before fetching its initial message history.
window.chatRoomTools = {...tools, previews: createChatPreviews(window)};
bindRoomDetails(window, api, tools);
bindPolls(window, api);
