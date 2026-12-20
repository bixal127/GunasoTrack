// Categories and versioned SLA rules administration (templates/admin/categories.html).
(() => {
    const editModal = new bootstrap.Modal('#editModal');
    const slaModal = new bootstrap.Modal('#slaModal');
    const editForm = document.getElementById('editForm');
    const versionForm = document.getElementById('versionForm');
    let categories = [];
    let departments = [];
    let editing = null;

    function counting(rule) {
        return rule.useBusinessHours ? 'Office hours' : 'Every hour (24/7)';
    }

    async function loadCategories() {
        categories = await Api.get('/api/v1/admin/categories');
        const rows = document.getElementById('categoryRows');
        rows.innerHTML = categories.map(c => {
            const rule = c.currentRule;
            return `
            <tr>
                <td class="fw-semibold">${Api.escape(c.name)}</td>
                <td>${Api.escape(c.departmentName)}</td>
                <td>${Forms.priorityBadge(c.defaultPriority)}</td>
                <td>${rule ? Forms.duration(rule.firstResponseMinutes) : '–'}</td>
                <td>${rule ? `${Forms.duration(rule.resolutionMinutes)}
                    <div class="small text-muted">v${rule.version} · ${counting(rule)}</div>` : '–'}</td>
                <td>${Forms.statusBadge(c.active)}</td>
                <td class="text-end text-nowrap">
                    <button type="button" class="btn btn-link btn-sm p-0 me-2 js-edit" aria-label="Edit ${Api.escape(c.name)}">Edit</button>
                    <button type="button" class="btn btn-link btn-sm p-0 js-sla" aria-label="SLA versions of ${Api.escape(c.name)}">SLA versions</button>
                </td>
            </tr>`;
        }).join('') || '<tr><td colspan="7" class="text-muted small">No categories yet.</td></tr>';
        rows.querySelectorAll('.js-edit').forEach((b, i) => b.addEventListener('click', () => openEdit(categories[i])));
        rows.querySelectorAll('.js-sla').forEach((b, i) => b.addEventListener('click', () => openVersions(categories[i])));
    }

    async function loadDepartments() {
        departments = await Api.get('/api/v1/admin/departments');
        // New categories may only use active departments.
        Forms.options(document.getElementById('newDepartment'), departments.filter(d => d.active), d => d.id, d => d.name);
    }

    // ------------------------------------------------------------------ add
    const categoryForm = document.getElementById('categoryForm');
    Forms.handle(categoryForm, data => Api.post('/api/v1/admin/categories', data), created => {
        categoryForm.reset();
        Forms.toast(`${created.name} added with version 1 of its deadlines.`);
        loadCategories();
    });

    // ------------------------------------------------------------------ edit
    function openEdit(category) {
        editing = category;
        Forms.clearErrors(editForm);
        // The current department stays selectable even if it has been deactivated since.
        const choices = departments.filter(d => d.active || d.id === category.departmentId);
        Forms.options(editForm.elements.departmentId, choices, d => d.id, d => d.name, category.departmentId);
        editForm.elements.name.value = category.name;
        editForm.elements.defaultPriority.value = category.defaultPriority;
        editForm.elements.active.checked = category.active;
        editModal.show();
    }

    Forms.handle(editForm, data => Api.put(`/api/v1/admin/categories/${editing.id}`, data), () => {
        editModal.hide();
        Forms.toast('Saved.');
        loadCategories();
    });

    // ------------------------------------------------------------------ SLA versions
    async function openVersions(category) {
        document.getElementById('slaTitle').textContent = `SLA rule versions: ${category.name}`;
        versionForm.reset();
        Forms.clearErrors(versionForm);
        versionForm.elements.categoryId.value = category.id;
        const current = category.currentRule;
        if (current) {   // start the new version from the current one
            versionForm.elements['sla.priority'].value = current.priority;
            versionForm.elements['sla.firstResponseMinutes'].value = current.firstResponseMinutes / 60;
            versionForm.elements['sla.resolutionMinutes'].value = current.resolutionMinutes / 60;
            versionForm.elements['sla.useBusinessHours'].checked = current.useBusinessHours;
        }
        await loadVersions(category.id);
        slaModal.show();
    }

    async function loadVersions(categoryId) {
        const versions = await Api.get(`/api/v1/admin/sla-rules?categoryId=${categoryId}`);
        document.getElementById('versionRows').innerHTML = versions.map((r, i) => `
            <tr class="${i === 0 ? 'table-primary' : ''}">
                <td>v${r.version}${i === 0 ? ' <span class="badge text-bg-primary">current</span>' : ''}</td>
                <td>${Forms.priorityBadge(r.priority)}</td>
                <td>${Forms.duration(r.firstResponseMinutes)}</td>
                <td>${Forms.duration(r.resolutionMinutes)}</td>
                <td>${counting(r)}</td>
                <td class="small">${Forms.dateTime(r.createdAt)}<div class="text-muted">${Api.escape(r.createdByName)}</div></td>
            </tr>`).join('');
    }

    Forms.handle(versionForm, data => Api.post('/api/v1/admin/sla-rules', data), rule => {
        Forms.toast(`Version ${rule.version} added. New complaints use it from now on.`);
        loadVersions(rule.categoryId);
        loadCategories();
    });

    Promise.all([loadDepartments(), loadCategories()]).catch(e => Forms.toast(e.message, true));
})();
