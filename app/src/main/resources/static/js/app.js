// Small enhancements. Every page works without this file; it adds the theme choice and the back button
// on the error page.
document.addEventListener('click', function (event) {
    var button = event.target.closest('[data-theme-choice]');
    if (!button) {
        return;
    }
    var choice = button.dataset.themeChoice;
    try {
        if (choice === 'system') {
            localStorage.removeItem('theme');
        } else {
            localStorage.setItem('theme', choice);
        }
    } catch (ignored) {
        // Storage can be blocked; the choice then lasts for this page only.
    }
    if (choice === 'system') {
        delete document.documentElement.dataset.theme;
    } else {
        document.documentElement.dataset.theme = choice;
    }
    document.querySelectorAll('[data-theme-choice]').forEach(function (other) {
        other.setAttribute('aria-pressed', String(other === button));
    });
});

document.addEventListener('DOMContentLoaded', function () {
    var saved = null;
    try {
        saved = localStorage.getItem('theme');
    } catch (ignored) {
        saved = null;
    }
    var active = saved === 'dark' || saved === 'light' ? saved : 'system';
    document.querySelectorAll('[data-theme-choice]').forEach(function (button) {
        button.setAttribute('aria-pressed', String(button.dataset.themeChoice === active));
    });
});

// The error page offers to go back to the form that was refused, with the person's input still in it.
document.addEventListener('click', function (event) {
    if (event.target.closest('[data-history-back]')) {
        history.back();
    }
});

document.addEventListener('DOMContentLoaded', function () {
    if (history.length > 1) {
        document.querySelectorAll('[data-history-back]').forEach(function (button) {
            button.hidden = false;
        });
    }
});
