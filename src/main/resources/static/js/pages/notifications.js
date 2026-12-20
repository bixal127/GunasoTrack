// The signed-in user's notifications (templates/notifications.html). Opening one marks it read.
(() => {
    const list = document.getElementById('list');
    const unreadOnly = document.getElementById('unreadOnly');
    const e = Api.escape;
    let page = 0;

    function item(n) {
        const body = `
            <div class="d-flex gap-3">
                <i class="bi bi-${e(n.icon)} fs-5 ${n.read ? 'text-muted' : 'text-primary'}" aria-hidden="true"></i>
                <div class="flex-grow-1">
                    <div class="${n.read ? '' : 'fw-semibold'}">${e(n.message)}</div>
                    <div class="small text-muted">${Forms.dateTime(n.createdAt)}${n.read ? '' : ' · <span class="text-primary">New</span>'}</div>
                </div>
            </div>`;
        return n.link
            ? `<a class="list-group-item list-group-item-action py-3" href="${e(n.link)}" data-id="${n.id}" data-read="${n.read}">${body}</a>`
            : `<div class="list-group-item py-3">${body}</div>`;
    }

    async function load() {
        const result = await Api.get(`/api/v1/notifications?unreadOnly=${unreadOnly.checked}&page=${page}&size=20`);
        list.innerHTML = result.content.map(item).join('') || `
            <div class="list-group-item py-4 text-center text-muted">
                ${unreadOnly.checked ? 'Nothing unread.' : 'No notifications yet. Updates on complaints will appear here.'}
            </div>`;
        const lastPage = Math.max(result.totalPages - 1, 0);
        document.getElementById('pageInfo').textContent = result.totalElements
            ? `${result.totalElements} notification${result.totalElements === 1 ? '' : 's'} · page ${page + 1} of ${lastPage + 1}` : '';
        document.getElementById('prevPage').disabled = page === 0;
        document.getElementById('nextPage').disabled = page >= lastPage;
    }

    const reload = () => load().then(() => window.Bell?.refresh()).catch(error => list.innerHTML =
        `<div class="list-group-item text-danger small">${e(error.message)}</div>`);

    // Mark read before following the link; if that fails, still go.
    list.addEventListener('click', async event => {
        const link = event.target.closest('a[data-id]');
        if (!link || link.dataset.read === 'true') return;
        event.preventDefault();
        try { await Api.post(`/api/v1/notifications/${link.dataset.id}/read`); } catch { /* go anyway */ }
        window.location.href = link.getAttribute('href');
    });
    document.getElementById('readAll').addEventListener('click', async () => {
        try {
            await Api.post('/api/v1/notifications/read-all');
            Forms.toast('All notifications marked as read.');
            reload();
        } catch (error) {
            Forms.toast(error.message, true);
        }
    });
    unreadOnly.addEventListener('change', () => { page = 0; reload(); });
    document.getElementById('prevPage').addEventListener('click', () => { page--; reload(); });
    document.getElementById('nextPage').addEventListener('click', () => { page++; reload(); });
    reload();
})();
