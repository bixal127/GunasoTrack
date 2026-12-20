// Public tracking by ticket number (templates/public/track.html). Uses only the public API: no personal data.
(() => {
    const form = document.getElementById('trackForm');
    const input = document.getElementById('ticketNo');
    const result = document.getElementById('result');
    const e = Api.escape;

    function render(t) {
        const photos = t.photos.length ? `
            <h2 class="h6 fw-bold mt-3">Photos after the repair</h2>
            <div class="d-flex flex-wrap gap-2">${t.photos.map(p => `
                <a href="${p.url}" target="_blank" rel="noopener"><img class="photo-thumb" src="${p.url}"
                   alt="Photo after the repair" loading="lazy"></a>`).join('')}</div>` : '';
        result.innerHTML = `
            <div class="card border-0 shadow-sm"><div class="card-body">
                <div class="d-flex flex-wrap justify-content-between align-items-center gap-2 mb-2">
                    <span class="ticket-no fw-semibold">${e(t.ticketNo)}</span>
                    <span>${Forms.complaintBadge(t.status, t.statusLabel)} ${Forms.slaBadge(t.slaStatus, t.slaStatusLabel)}</span>
                </div>
                <dl class="row small mb-3">
                    <dt class="col-sm-4">Problem</dt><dd class="col-sm-8">${e(t.categoryName)}</dd>
                    <dt class="col-sm-4">Department</dt><dd class="col-sm-8">${e(t.departmentName)}</dd>
                    <dt class="col-sm-4">Ward</dt><dd class="col-sm-8">Ward No. ${t.wardNo}</dd>
                    <dt class="col-sm-4">Filed</dt><dd class="col-sm-8">${Forms.dateTime(t.filedAt)}</dd>
                    <dt class="col-sm-4">To be fixed by</dt><dd class="col-sm-8">${Forms.dateTime(t.resolutionDueAt)}</dd>
                </dl>
                <h2 class="h6 fw-bold">Progress</h2>
                <ol class="timeline small mb-0">${t.timeline.map(h => `
                    <li><strong>${e(h.actionLabel)}</strong> · ${e(h.statusLabel)}
                        <div class="text-muted">${Forms.dateTime(h.at)}</div></li>`).join('')}</ol>
                ${photos}
            </div></div>`;
    }

    async function track(ticketNo) {
        result.innerHTML = '<p class="text-muted">Looking it up…</p>';
        try {
            render(await Api.get(`/api/v1/public/track/${encodeURIComponent(ticketNo)}`));
            history.replaceState(null, '', `/track/${encodeURIComponent(ticketNo)}`);
        } catch (error) {
            const message = error.status === 404
                ? 'No complaint has this ticket number. Check it and try again (it looks like GRV-2026-000123).'
                : error.message;
            result.innerHTML = `<div class="alert alert-warning">${e(message)}</div>`;
        }
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        const ticketNo = input.value.trim().toUpperCase();
        if (ticketNo) track(ticketNo);
        else input.focus();
    });

    if (input.value.trim()) track(input.value.trim().toUpperCase());
})();
