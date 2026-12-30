export function messageFor(element) {
    return (text, type) => {
        element.textContent = text;
        element.classList.remove('error', 'success');
        if (type) element.classList.add(type);
    };
}

export function bindCounter(input, output, format = String) {
    const update = () => { output.textContent = format(input.value.length); };
    input.addEventListener('input', update);
    update();
    return update;
}

// Read and validate first so fields can receive focus before disabling the form.
export function bindSubmit(form, {button, lock = button, busyLabel, read, send}) {
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (form.hidden || lock.disabled || button.disabled) return;
        const payload = read();
        if (payload == null) return;
        const label = button.textContent;
        lock.disabled = true;
        if (busyLabel) button.textContent = busyLabel;
        try {
            await send(payload);
        } finally {
            lock.disabled = false;
            if (busyLabel) button.textContent = label;
        }
    });
}
