// The dashboard (templates/dashboard.html). One summary from the server per role; this file only draws it:
// figure tiles, the role's work queue, Chart.js charts (each with a table view) and the most overdue cases.
(() => {
    const e = Api.escape;
    const box = document.getElementById('dashboard');
    // Validated palette (dataviz skill): slot 1 blue, slot 2 orange. One series = slot 1, no legend.
    const SERIES = ['#257de0', '#f47230'];
    const INK = '#666666';
    const GRID = '#e9ecef';

    function tile(s) {
        const body = `
            <div class="card border-0 shadow-sm h-100 stat-tile stat-${e(s.tone)}">
                <div class="card-body py-3">
                    <div class="display-6 fw-semibold lh-1 mb-1">${e(s.value)}</div>
                    <div class="small text-muted">${e(s.label)}</div>
                </div>
            </div>`;
        return `<div class="col-6 col-lg-3">${s.link
            ? `<a class="text-reset text-decoration-none d-block h-100" href="${e(s.link)}">${body}</a>` : body}</div>`;
    }

    function queue(q) {
        const rows = q.rows.map(c => `
            <a class="list-group-item list-group-item-action py-2" href="/complaints/${c.id}">
                <div class="d-flex flex-wrap justify-content-between gap-2">
                    <span class="fw-semibold">${e(c.title)}</span>
                    <span>${Forms.complaintBadge(c.status, c.statusLabel)} ${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)}
                        ${Forms.escalationBadge(c.escalationLevel)}</span>
                </div>
                <div class="small text-muted"><span class="ticket-no">${e(c.ticketNo)}</span> · ${e(c.categoryName)}
                    · Ward No. ${c.wardNo}${c.dueAt ? ` · due ${Forms.dateTime(c.dueAt)}` : ''}</div>
            </a>`).join('');
        return `
            <section class="mb-4" aria-labelledby="queueHeading">
                <div class="d-flex justify-content-between align-items-baseline mb-2">
                    <h2 class="h6 fw-bold mb-0" id="queueHeading">${e(q.title)}</h2>
                    <a class="small" href="${e(q.link)}">See all</a>
                </div>
                <div class="list-group shadow-sm">${rows
                    || `<div class="list-group-item text-muted small py-3">${e(q.emptyText)}</div>`}</div>
            </section>`;
    }

    function chartCard(c) {
        const hasData = c.labels.length > 0;
        const head = `<th scope="col">${c.series.length > 1 ? '' : 'Group'}</th>`
            + c.series.map(s => `<th scope="col" class="text-end">${e(s.label)}</th>`).join('');
        const body = c.labels.map((label, i) => `<tr><th scope="row" class="fw-normal">${e(label)}</th>`
            + c.series.map(s => `<td class="text-end">${s.values[i] == null ? '–' : s.values[i]}</td>`).join('')
            + '</tr>').join('');
        return `
            <div class="col-lg-6">
                <figure class="card border-0 shadow-sm h-100 mb-0">
                    <div class="card-body">
                        <figcaption class="h6 fw-bold mb-1">${e(c.title)}</figcaption>
                        ${c.note ? `<p class="small text-muted mb-2">${e(c.note)}</p>` : ''}
                        ${hasData ? `
                            <div class="chart-box"><canvas id="chart-${e(c.id)}" role="img"
                                aria-label="${e(c.title)}. The table below has the same figures."></canvas></div>
                            <details class="small mt-2">
                                <summary>Show as a table</summary>
                                <table class="table table-sm mt-2 mb-0"><thead><tr>${head}</tr></thead>
                                    <tbody>${body}</tbody></table>
                            </details>`
                            : '<p class="small text-muted mb-0 py-4 text-center">No data for this period yet.</p>'}
                    </div>
                </figure>
            </div>`;
    }

    function draw(c) {
        const canvas = document.getElementById(`chart-${c.id}`);
        if (!canvas || typeof Chart === 'undefined') return;
        const line = c.type === 'line';
        const unit = c.unit === '%' ? '%' : ` ${c.unit}`;
        new Chart(canvas, {
            type: c.type,
            data: {
                labels: c.labels,
                datasets: c.series.map((s, i) => ({
                    label: s.label,
                    data: s.values,
                    backgroundColor: SERIES[i],
                    borderColor: SERIES[i],
                    borderWidth: line ? 2 : 0,
                    borderRadius: 4,
                    maxBarThickness: 28,
                    pointRadius: line ? 4 : 0,
                    pointHoverRadius: 6,
                    tension: 0
                }))
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                indexAxis: !line && c.labels.length > 6 ? 'y' : 'x',   // many groups: horizontal bars fit names
                interaction: { mode: 'index', intersect: false },
                plugins: {
                    legend: { display: c.series.length > 1, labels: { color: INK, usePointStyle: true } },
                    tooltip: { callbacks: { label: ctx => `${ctx.dataset.label}: ${ctx.formattedValue}${unit}` } }
                },
                scales: {
                    x: { grid: { display: line, color: GRID }, ticks: { color: INK }, beginAtZero: true,
                         max: c.unit === '%' && c.labels.length > 6 ? 100 : undefined },
                    y: { grid: { color: GRID }, ticks: { color: INK, precision: 0 }, beginAtZero: true,
                         max: c.unit === '%' && c.labels.length <= 6 ? 100 : (c.unit === 'out of 5' ? 5 : undefined) }
                }
            }
        });
    }

    function critical(list) {
        const rows = list.map(c => `
            <tr>
                <td><a class="fw-semibold text-decoration-none" href="/complaints/${c.id}">${e(c.title)}</a>
                    <div class="text-muted"><span class="ticket-no">${e(c.ticketNo)}</span></div></td>
                <td class="d-none d-md-table-cell">${e(c.departmentName)}<div class="text-muted">Ward No. ${c.wardNo}</div></td>
                <td class="text-end"><span class="text-danger-emphasis fw-semibold">${overdue(c.overdueMinutes)}</span>
                    <div>${Forms.escalationBadge(c.escalationLevel)}</div></td>
            </tr>`).join('');
        return `
            <section class="mt-4" aria-labelledby="criticalHeading">
                <h2 class="h6 fw-bold mb-1" id="criticalHeading"><i class="bi bi-exclamation-octagon text-danger me-1"
                    aria-hidden="true"></i>Most overdue open cases</h2>
                <p class="small text-muted">The deadline running now has passed. Cases on hold are left out.</p>
                <div class="card border-0 shadow-sm"><div class="table-responsive">
                    <table class="table table-hover align-middle small mb-0">
                        <thead class="table-light"><tr><th scope="col">Complaint</th>
                            <th scope="col" class="d-none d-md-table-cell">Where</th>
                            <th scope="col" class="text-end">Overdue by</th></tr></thead>
                        <tbody>${rows || '<tr><td colspan="3" class="text-muted text-center py-3">Nothing is overdue. Well done.</td></tr>'}</tbody>
                    </table>
                </div></div>
            </section>`;
    }

    /** Clock time past the deadline, in the largest sensible unit. */
    function overdue(minutes) {
        if (minutes < 60) return `${minutes} min`;
        if (minutes < 48 * 60) return `${Math.floor(minutes / 60)} h`;
        return `${Math.floor(minutes / 1440)} days`;
    }

    (async () => {
        try {
            const [d, me] = await Promise.all([Api.get('/api/v1/dashboard/summary'), Api.get('/api/v1/me')]);
            const covers = me.assignments.map(a => `${a.departmentName}${a.wardNo == null ? '' : `, Ward No. ${a.wardNo}`}`);
            if (covers.length) document.getElementById('covers').textContent = `You cover: ${covers.join('; ')}.`;

            box.innerHTML = `
                <div class="row g-3 mb-4">${d.stats.map(tile).join('')}</div>
                ${d.queue ? queue(d.queue) : ''}
                ${d.charts.length ? `
                    <div class="d-flex justify-content-between align-items-baseline mb-2">
                        <h2 class="h6 fw-bold mb-0">Performance</h2>
                        ${d.periodLabel ? `<span class="small text-muted">Last 30 days: ${e(d.periodLabel)}</span>` : ''}
                    </div>
                    <div class="row g-3">${d.charts.map(chartCard).join('')}</div>` : ''}
                ${d.role !== 'CITIZEN' && d.role !== 'FIELD_STAFF' && d.role !== 'WARD_OFFICER' ? critical(d.critical) : ''}`;
            d.charts.forEach(draw);
        } catch (error) {
            box.innerHTML = `<div class="alert alert-danger small">${e(error.message)}</div>`;
        }
    })();
})();
