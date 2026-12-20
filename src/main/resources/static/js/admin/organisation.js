// Wards and departments administration (templates/admin/organisation.html).
(() => {
    const editModal = new bootstrap.Modal('#editModal');
    const editForm = document.getElementById('editForm');
    let editUrl = null;   // where the open edit dialog saves to
    let afterEdit = null; // which list to reload afterwards

    function editButton(label) {
        return `<button type="button" class="btn btn-link btn-sm p-0 js-edit" aria-label="Edit ${Api.escape(label)}">Edit</button>`;
    }

    function openEdit(title, url, item, reload) {
        Forms.clearErrors(editForm);
        document.getElementById('editTitle').textContent = title;
        editForm.elements.name.value = item.name;
        editForm.elements.active.checked = item.active;
        editUrl = url;
        afterEdit = reload;
        editModal.show();
    }

    Forms.handle(editForm, data => Api.put(editUrl, data), () => {
        editModal.hide();
        Forms.toast('Saved.');
        afterEdit();
    });

    // ------------------------------------------------------------------ wards
    async function loadWards() {
        const rows = document.getElementById('wardRows');
        const wards = await Api.get('/api/v1/admin/wards');
        rows.innerHTML = wards.map(w => `
            <tr data-id="${w.id}">
                <td>${w.wardNo}</td><td>${Api.escape(w.name)}</td><td>${Forms.statusBadge(w.active)}</td>
                <td class="text-end">${editButton(w.name)}</td>
            </tr>`).join('') || '<tr><td colspan="4" class="text-muted small">No wards yet.</td></tr>';
        rows.querySelectorAll('.js-edit').forEach((button, i) => button.addEventListener('click', () =>
            openEdit(`Edit ward No. ${wards[i].wardNo}`, `/api/v1/admin/wards/${wards[i].id}`, wards[i], loadWards)));
    }

    const wardForm = document.getElementById('wardForm');
    Forms.handle(wardForm, data => Api.post('/api/v1/admin/wards', data), ward => {
        wardForm.reset();
        Forms.toast(`Ward No. ${ward.wardNo} added.`);
        loadWards();
    });

    // ------------------------------------------------------------------ departments
    async function loadDepartments() {
        const rows = document.getElementById('departmentRows');
        const departments = await Api.get('/api/v1/admin/departments');
        rows.innerHTML = departments.map(d => `
            <tr data-id="${d.id}">
                <td>${Api.escape(d.name)}</td><td>${Forms.statusBadge(d.active)}</td>
                <td class="text-end">${editButton(d.name)}</td>
            </tr>`).join('') || '<tr><td colspan="3" class="text-muted small">No departments yet.</td></tr>';
        rows.querySelectorAll('.js-edit').forEach((button, i) => button.addEventListener('click', () =>
            openEdit(`Edit ${departments[i].name}`, `/api/v1/admin/departments/${departments[i].id}`, departments[i],
                loadDepartments)));
    }

    const departmentForm = document.getElementById('departmentForm');
    Forms.handle(departmentForm, data => Api.post('/api/v1/admin/departments', data), department => {
        departmentForm.reset();
        Forms.toast(`${department.name} added.`);
        loadDepartments();
    });

    loadWards().catch(e => Forms.toast(e.message, true));
    loadDepartments().catch(e => Forms.toast(e.message, true));
})();
