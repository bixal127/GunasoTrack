// Reports (templates/staff/reports.html): three tables for a period, and the monthly PDF download.
(() => {
    const e = Api.escape;
    const period = document.getElementById('period');
    const error = document.getElementById('periodError');

    /** Today in Nepal as yyyy-mm-dd, plus or minus some days. */
    function nepalDate(offsetDays = 0) {
        const d = new Date(Date.now() + offsetDays * 86400000);
        return d.toLocaleDateString('en-CA', { timeZone: 'Asia/Kathmandu' });
    }

    function table(headers, rows) {
        if (!rows.length) return '<p class="small text-muted mb-0">Nothing in this period.</p>';
        return `<table class="table table-sm small mb-0">
            <thead><tr>${headers.map((h, i) => `<th scope="col"${i ? ' class="text-end"' : ''}>${h}</th>`).join('')}</tr></thead>
            <tbody>${rows.map(r => `<tr>${r.map((cell, i) => i
                ? `<td class="text-end">${cell}</td>` : `<th scope="row" class="fw-normal">${e(cell)}</th>`).join('')}</tr>`).join('')}</tbody>
        </table>`;
    }

    function hours(h) {
        if (h == null) return '–';
        return h < 48 ? `${h} h` : `${Math.round(h / 24 * 10) / 10} days`;
    }

    async function load() {
        const params = new URLSearchParams(new FormData(period));
        const group = period.elements.groupBy.value === 'WARD' ? 'Ward' : 'Department';
        try {
            const [compliance, resolution, categories] = await Promise.all([
                Api.get(`/api/v1/reports/sla-compliance?${params}`),
                Api.get(`/api/v1/reports/resolution-time?${params}`),
                Api.get(`/api/v1/reports/categories?${params}`)]);
            error.classList.add('d-none');
            document.getElementById('compliance').innerHTML = table([group, 'On time', 'Resolved', 'Share'],
                compliance.map(r => [r.name, r.met, r.total, r.percent == null ? '–' : `${r.percent}%`]));
            document.getElementById('resolution').innerHTML = table([group, 'Resolved', 'Average'],
                resolution.map(r => [r.name, r.resolved, hours(r.averageHours)]));
            document.getElementById('categories').innerHTML = table(['Category', 'Complaints'],
                categories.map(r => [r.name, r.complaints]));
        } catch (err) {
            error.textContent = err.message;
            error.classList.remove('d-none');
        }
    }

    period.elements.from.value = nepalDate(-29);
    period.elements.to.value = nepalDate();
    period.addEventListener('change', load);
    load();

    // Monthly PDF: last month by default (the latest complete one).
    const monthly = document.getElementById('monthly');
    const now = new Date(nepalDate() + 'T00:00:00');
    const last = new Date(now.getFullYear(), now.getMonth() - 1, 1);
    monthly.elements.month.value = `${last.getFullYear()}-${String(last.getMonth() + 1).padStart(2, '0')}`;
    monthly.elements.month.max = nepalDate().slice(0, 7);
    Api.get('/api/v1/public/wards').then(wards =>
        Forms.options(monthly.elements.wardId, wards, w => w.id, w => `Ward No. ${w.wardNo}`)).catch(() => {});
    monthly.addEventListener('submit', event => {
        event.preventDefault();
        const params = new URLSearchParams(new FormData(monthly));
        if (!params.get('wardId')) params.delete('wardId');
        location.href = `/api/v1/reports/monthly.pdf?${params}`;
    });
})();
