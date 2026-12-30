// Keep the URL of the parent post when opening a discussion. Follow lists have their own deep links.
export function historyModal({type, valueKey, url, onOpen, onClose}, env = window) {
    const {document, history} = env;
    const key = type + 'Modal';
    const modal = document.getElementById(key);
    const bodyClass = type + '-modal-open';

    function show(value) {
        modal.classList.remove('hidden');
        document.body.classList.add(bodyClass);
        return onOpen(value);
    }

    function open(value) {
        const previous = history.state;
        const state = {[key]: true, [valueKey]: value};
        if (url) history.pushState(state, '', url(value));
        else {
            state.parentBoardModalId = previous?.boardModal ? previous.boardId : previous?.parentBoardModalId;
            history.pushState(state, '');
        }
        return show(value);
    }

    function close(fromHistory = false) {
        modal.classList.add('hidden');
        document.body.classList.remove(bodyClass);
        onClose();
        if (!fromHistory && history.state?.[key]) history.back();
    }

    function restore(state) {
        if (state?.[key] && state[valueKey]) show(state[valueKey]);
        else if (!modal.classList.contains('hidden')) close(true);
    }

    for (const part of ['Overlay', 'Close']) {
        document.getElementById(key + part).addEventListener('click', () => close());
    }
    env.addEventListener('popstate', event => restore(event.state));
    restore(history.state);
    return {open, close};
}
