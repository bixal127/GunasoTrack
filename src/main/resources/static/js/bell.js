// The number of unread notifications on the bell in the navbar (fragments/layout.html). Checked when a page
// opens and every two minutes while the tab is visible.
window.Bell = (() => {
    const badge = document.getElementById('bellCount');

    async function refresh() {
        if (!badge || document.hidden) return;
        try {
            const { count } = await Api.get('/api/v1/notifications/unread-count');
            badge.textContent = count > 99 ? '99+' : String(count);
            badge.classList.toggle('d-none', count === 0);
            badge.parentElement.setAttribute('aria-label', count ? `Notifications, ${count} unread` : 'Notifications');
        } catch {
            // Not important enough to show an error; the next check tries again.
        }
    }

    refresh();
    setInterval(refresh, 120_000);
    document.addEventListener('visibilitychange', refresh);
    return { refresh };
})();
