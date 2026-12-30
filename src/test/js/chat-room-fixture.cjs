const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {createRoomApi} = require('../../main/resources/static/js/chat/room-api.mjs');

function withCore(window) {
    const context = vm.createContext(Object.assign(window, {AbortController}));
    for (const name of ['client', 'ui']) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/core', name + '.js'), 'utf8'), context);
    }
    return window;
}

module.exports = {withCore, roomApi: window => createRoomApi(withCore(window))};
