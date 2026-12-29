(function () {
    function countdown(button, seconds) {
        const label = button.textContent;
        const until = Date.now() + Number(seconds) * 1000;
        function update() {
            const remaining = Math.ceil((until - Date.now()) / 1000);
            button.disabled = Number.isFinite(remaining) && remaining > 0;
            button.textContent = button.disabled ? `${label} (${remaining}초)` : label;
            if (button.disabled) setTimeout(update, 1000);
        }
        update();
    }

    window.verificationResend = countdown;
    const button = document.getElementById('registrationResend');
    if (button) {
        let submitting = false;
        countdown(button, button.dataset.resendSeconds);
        button.form.addEventListener('submit', event => {
            if (button.disabled) event.preventDefault();
            else {
                submitting = true;
                button.disabled = true;
            }
        });
        window.addEventListener('pageshow', event => {
            if (event.persisted && submitting) {
                submitting = false;
                button.disabled = false;
            }
        });
    }
})();
