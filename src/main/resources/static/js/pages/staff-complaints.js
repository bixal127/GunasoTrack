// The staff case list (templates/staff/complaints.html). The filters live in the address (?status=NEW&...),
// so a dashboard link opens the list already filtered and the back button works.
(() => {
    const form = document.getElementById('filters');
    const rows = document.getElementById('rows');
    const e = Api.escape;
    const OPEN = ['NEW', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD', 'REOPENED'];
    const PAGE_SIZE = 20;
    let page = 0;

    /** The form as query parameters. "Any open" becomes the five open statuses. */
    function query() {
        const params = new URLSearchParams();
        for (const [name, value] of new FormData(form)) {
            if (!value) continue;
            if (name === 'status' && value === 'OPEN') OPEN.forEach(s => params.append('status', s));
            else params.append(name, value);
        }
        return params;
    }

    /** Fills the form from the address, so links like /staff/complaints?slaStatus=BREACHED work. */
    function fillFromAddress() {
        const params = new URLSearchParams(location.search);
        const statuses = params.getAll('status');
        form.elements.status.value = statuses.length > 1 && statuses.every(s => OPEN.includes(s)) ? 'OPEN'
            : statuses[0] || '';
        for (const name of ['q', 'slaStatus', 'priority', 'sort', 'departmentId', 'categoryId', 'wardId', 'from', 'to']) {
            if (params.has(name)) form.elements[name].value = params.get(name);
        }
        form.elements.assignedToMe.checked = params.get('assignedToMe') === 'true';
        form.elements.escalated.checked = params.get('escalated') === 'true';
        page = Math.max(Number(params.get('page')) || 0, 0);
    }

    function dueCell(c) {
        if (!c.dueAt || ['RESOLVED', 'CLOSED', 'REJECTED', 'MERGED'].includes(c.status)) return '<span class="text-muted">–</span>';
        return `${Forms.dateTime(c.dueAt)}<div>${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)}</div>`;
    }

    async function load() {
        const params = query();
        const address = new URLSearchParams(params);
        if (page) address.set('page', page);
        history.replaceState(null, '', address.size ? `?${address}` : location.pathname);

        params.set('page', page);
        params.set('size', PAGE_SIZE);
        const result = await Api.get(`/api/v1/complaints?${params}`);
        rows.innerHTML = result.content.map(c => `
            <tr>
                <td>
                    <a class="fw-semibold text-decoration-none" href="/complaints/${c.id}">${e(c.title)}</a>
                    <div class="text-muted"><span class="ticket-no">${e(c.ticketNo)}</span> · ${e(c.categoryName)}
                        <span class="d-md-none">· Ward No. ${c.wardNo}</span></div>
                </td>
                <td class="d-none d-md-table-cell">Ward No. ${c.wardNo}<div class="text-muted">${e(c.departmentName)}</div></td>
                <td>${Forms.complaintBadge(c.status, c.statusLabel)} ${Forms.escalationBadge(c.escalationLevel)}
                    <span class="d-sm-none">${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)}</span></td>
                <td class="d-none d-lg-table-cell">${Forms.priorityBadge(c.priority)}</td>
                <td class="d-none d-sm-table-cell">${dueCell(c)}</td>
                <td class="d-none d-lg-table-cell">${c.assignedStaffName ? e(c.assignedStaffName) : '<span class="text-muted">Not assigned</span>'}</td>
            </tr>`).join('') || `
            <tr><td colspan="6" class="text-center py-4 text-muted">No cases match these filters.</td></tr>`;

        const lastPage = Math.max(result.totalPages - 1, 0);
        document.getElementById('pageInfo').textContent = result.totalElements
            ? `${result.totalElements} case${result.totalElements === 1 ? '' : 's'} · page ${page + 1} of ${lastPage + 1}` : '';
        document.getElementById('prevPage').disabled = page === 0;
        document.getElementById('nextPage').disabled = page >= lastPage;
        const csv = document.getElementById('exportCsv');
        if (csv) csv.href = `/api/v1/reports/complaints.csv?${query()}`;
    }

    const reload = () => load().catch(error => rows.innerHTML =
        `<tr><td colspan="6" class="text-danger">${e(error.message)}</td></tr>`);

    // Typing waits a moment; the other filters apply at once. A new filter goes back to page 1.
    let typing;
    form.addEventListener('input', event => {
        clearTimeout(typing);
        typing = setTimeout(() => { page = 0; reload(); }, event.target.name === 'q' ? 350 : 0);
    });
    form.addEventListener('submit', event => { event.preventDefault(); page = 0; reload(); });
    form.addEventListener('reset', () => setTimeout(() => { page = 0; reload(); }));
    document.getElementById('prevPage').addEventListener('click', () => { page--; reload(); });
    document.getElementById('nextPage').addEventListener('click', () => { page++; reload(); });

    (async () => {
        try {
            const [categories, wards] = await Promise.all([Api.get('/api/v1/public/categories'),
                Api.get('/api/v1/public/wards')]);
            const departments = [...new Map(categories.map(c => [c.departmentId,
                { id: c.departmentId, name: c.departmentName }])).values()].sort((a, b) => a.name.localeCompare(b.name));
            Forms.options(form.elements.departmentId, departments, d => d.id, d => d.name);
            Forms.options(form.elements.categoryId, categories, c => c.id, c => c.name);
            Forms.options(form.elements.wardId, wards, w => w.id, w => `Ward No. ${w.wardNo}`);
        } catch {
            // The list still works without the dropdown choices.
        }
        fillFromAddress();
        reload();
    })();
})();
