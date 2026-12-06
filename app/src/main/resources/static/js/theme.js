// Applies a saved theme choice before the first paint, so the page does not flash the other scheme.
// Without a saved choice the theme follows prefers-color-scheme (UX and API Specification 4.11).
(function () {
    try {
        var saved = localStorage.getItem('theme');
        if (saved === 'dark' || saved === 'light') {
            document.documentElement.dataset.theme = saved;
        }
    } catch (ignored) {
        // Storage can be blocked; the system preference then applies.
    }
})();

// Controls that need a script, such as Copy buttons, stay hidden until it runs.
document.documentElement.classList.add("js");
