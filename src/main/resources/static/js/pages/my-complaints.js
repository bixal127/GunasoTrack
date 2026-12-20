// A citizen's own complaints (templates/citizen/mine.html).
(() => {
    const list = document.getElementById('list');
    const e = Api.escape;
    let page = 0;

    async function load() {
        const result = await Api.get(`/api/v1/complaints/mine?page=${page}&size=10`);
        list.innerHTML = result.content.map(c => `
            <a class="list-group-item list-group-item-action py-3" href="/complaints/${c.id}">
                <div class="d-flex flex-wrap justify-content-between gap-2">
                    <span class="fw-semibold">${e(c.title)}</span>
                    <span>${Forms.complaintBadge(c.status, c.statusLabel)} ${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)}</span>
                </div>
                <div class="small text-muted">
                    <span class="ticket-no">${e(c.ticketNo)}</span> · ${e(c.categoryName)} · Ward No. ${c.wardNo}
                    · filed ${Forms.dateTime(c.createdAt)}
                </div>
            </a>`).join('') || `
            <div class="list-group-item py-4 text-center">
                <p class="mb-2">You haven't filed any complaints yet.</p>
                <a class="btn btn-primary btn-sm" href="/complaints/new">File your first complaint</a>
            </div>`;
        const lastPage = Math.max(result.totalPages - 1, 0);
        document.getElementById('pageInfo').textContent = result.totalElements
            ? `${result.totalElements} complaint${result.totalElements === 1 ? '' : 's'} · page ${page + 1} of ${lastPage + 1}` : '';
        document.getElementById('prevPage').disabled = page === 0;
        document.getElementById('nextPage').disabled = page >= lastPage;
    }

    const reload = () => load().catch(error => list.innerHTML =
        `<div class="list-group-item text-danger small">${e(error.message)}</div>`);
    document.getElementById('prevPage').addEventListener('click', () => { page--; reload(); });
    document.getElementById('nextPage').addEventListener('click', () => { page++; reload(); });
    reload();
})();

// Complaints this citizen follows ("This is my problem too"). They open on the public tracking page.
(async () => {
    const e = Api.escape;
    try {
        const followed = await Api.get('/api/v1/complaints/following');
        if (!followed.length) return;
        document.getElementById('followingList').innerHTML = followed.map(c => `
            <a class="list-group-item list-group-item-action py-3" href="/track/${e(c.ticketNo)}">
                <div class="d-flex flex-wrap justify-content-between gap-2">
                    <span class="fw-semibold">${e(c.title)}</span>
                    <span>${Forms.complaintBadge(c.status, c.statusLabel)}</span>
                </div>
                <div class="small text-muted">
                    <span class="ticket-no">${e(c.ticketNo)}</span> · ${e(c.categoryName)} · Ward No. ${c.wardNo}
                    · filed ${Forms.dateTime(c.createdAt)}
                </div>
            </a>`).join('');
        document.getElementById('followingSection').classList.remove('d-none');
    } catch {
        // The main list above shows any connection problem.
    }
})();
