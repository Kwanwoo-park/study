(function() {
    const systemTheme = window.matchMedia?.('(prefers-color-scheme: dark)');
    const browserColor = document.querySelector('meta[name="theme-color"][data-dark]');
    const lightColor = browserColor?.content;
    let preference = storedPreference();
    const choiceSelector = '.themeChoice[data-theme]';
    const toggleSelector = '[data-theme-toggle]';

    function storedPreference() {
        try {
            const stored = localStorage.getItem('theme');
            if (stored === 'light' || stored === 'dark') return stored;
        } catch (error) {
            // The system preference is available when storage is disabled.
        }
        return 'system';
    }

    function isDarkTheme() {
        return preference === 'dark' || (preference === 'system' && systemTheme?.matches === true);
    }

    function renderTheme() {
        const dark = isDarkTheme();
        document.documentElement.style.colorScheme = dark ? 'dark' : 'light';
        if (browserColor) browserColor.content = dark ? browserColor.dataset.dark : lightColor;
        document.body?.classList.toggle('dark-mode', dark);
        document.querySelectorAll(choiceSelector).forEach(choice => {
            const selected = choice.dataset.theme === preference;
            choice.classList.toggle('active', selected);
            choice.setAttribute('aria-pressed', String(selected));
        });
        document.querySelector(toggleSelector)?.setAttribute('aria-pressed', String(dark));
    }

    function selectTheme(value) {
        preference = value;
        try {
            localStorage.setItem('theme', preference);
        } catch (error) {
            // The selection remains active on this page when storage is disabled.
        }
        renderTheme();
    }

    function initControls() {
        document.querySelectorAll(choiceSelector).forEach(choice => {
            choice.addEventListener('click', () => selectTheme(choice.dataset.theme));
        });
        document.querySelector(toggleSelector)?.addEventListener('click', () => {
            selectTheme(isDarkTheme() ? 'light' : 'dark');
        });
        renderTheme();
    }

    const updateSystemTheme = () => {
        if (preference === 'system') renderTheme();
    };

    // The app supplies its resolved theme for this document only.
    window.addEventListener('kwanwoo-theme', ({detail}) => {
        if (typeof detail !== 'boolean') return;
        preference = detail ? 'dark' : 'light';
        renderTheme();
    });

    renderTheme();
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initControls);
    } else {
        initControls();
    }
    if (systemTheme?.addEventListener) {
        systemTheme.addEventListener('change', updateSystemTheme);
    } else {
        systemTheme?.addListener(updateSystemTheme);
    }
})();
