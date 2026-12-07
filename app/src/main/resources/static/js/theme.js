// Applied before the first paint, so the page does not flash the other scheme.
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

// Controls that need a script stay hidden until it runs.
document.documentElement.classList.add("js");
