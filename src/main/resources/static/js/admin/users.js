// Users and staff assignments administration (templates/admin/users.html).
(() => {
    const ROLES = {
        CITIZEN: 'Citizen', FIELD_STAFF: 'Field staff', WARD_OFFICER: 'Ward officer',
        DEPARTMENT_HEAD: 'Department head', ADMIN: 'Administrator', AUDITOR: 'Auditor (Mayor\'s Office)'
    };
    const STAFF_ROLES = ['FIELD_STAFF', 'WARD_OFFICER', 'DEPARTMENT_HEAD', 'ADMIN', 'AUDITOR'];
    const ASSIGNED_ROLES = ['FIELD_STAFF', 'WARD_OFFICER', 'DEPARTMENT_HEAD'];
    const ASSIGNMENT_LABEL = { OFFICER: 'Ward officer', FIELD_STAFF: 'Field staff', HEAD: 'Department head' };

    const newModal = new bootstrap.Modal('#newModal');
    const editModal = new bootstrap.Modal('#editModal');
    const filterForm = document.getElementById('filterForm');
    const newForm = document.getElementById('newForm');
    const editForm = document.getElementById('editForm');
    const assignmentForm = document.getElementById('assignmentForm');

    let page = 0;
    let lastPage = 0;
    let editing = null;
    let wards = [];
    let departments = [];

    // Role pickers: the filter offers every role; creating offers staff roles only.
    document.querySelectorAll('.js-roles').forEach(select => {
        const codes = select.classList.contains('js-staff-roles') ? STAFF_ROLES : Object.keys(ROLES);
        Admin.options(select, codes.map(code => ({ code })), r => r.code, r => ROLES[r.code]);
    });

    function status(user) {
        if (!user.active) return Admin.statusBadge(false);
        if (user.locked) return '<span class="badge text-bg-warning">Locked for now</span>';
        return Admin.statusBadge(true);
    }

    async function loadUsers() {
        const filter = Admin.read(filterForm);
        const params = new URLSearchParams({ page, size: 20 });
        filter.role && params.set('role', filter.role);
        filter.q && params.set('q', filter.q);
        const result = await Api.get(`/api/v1/admin/users?${params}`);
        lastPage = Math.max(result.totalPages - 1, 0);

        const rows = document.getElementById('userRows');
        rows.innerHTML = result.content.map(u => `
            <tr>
                <td class="fw-semibold">${Api.escape(u.fullName)}</td>
                <td class="small">${Api.escape(u.email)}</td>
                <td>${Api.escape(u.roleLabel)}</td>
                <td>${status(u)}</td>
                <td class="text-end"><button type="button" class="btn btn-link btn-sm p-0 js-edit"
                    aria-label="Edit ${Api.escape(u.fullName)}">Edit</button></td>
            </tr>`).join('') || '<tr><td colspan="5" class="text-muted small">No users match.</td></tr>';
        rows.querySelectorAll('.js-edit').forEach((b, i) => b.addEventListener('click', () => openEdit(result.content[i])));

        document.getElementById('pageInfo').textContent =
            `${result.totalElements} user${result.totalElements === 1 ? '' : 's'} · page ${result.page + 1} of ${lastPage + 1}`;
        document.getElementById('prevPage').disabled = page === 0;
        document.getElementById('nextPage').disabled = page >= lastPage;
    }

    filterForm.addEventListener('submit', event => {
        event.preventDefault();
        page = 0;
        loadUsers().catch(e => Admin.toast(e.message, true));
    });
    document.getElementById('prevPage').addEventListener('click', () => { page--; loadUsers(); });
    document.getElementById('nextPage').addEventListener('click', () => { page++; loadUsers(); });

    // ------------------------------------------------------------------ create
    document.getElementById('newUserButton').addEventListener('click', () => {
        newForm.reset();
        Admin.clearErrors(newForm);
        newModal.show();
    });

    Admin.handle(newForm, data => Api.post('/api/v1/admin/users', data), created => {
        newModal.hide();
        Admin.toast(`Account created for ${created.fullName}.`);
        loadUsers();
        if (ASSIGNED_ROLES.includes(created.role)) {
            openEdit(created);   // next step for staff: say which ward and department they cover
        }
    });

    // ------------------------------------------------------------------ edit
    function openEdit(user) {
        editing = user;
        Admin.clearErrors(editForm);
        document.getElementById('editTitle').textContent = `Edit ${user.fullName}`;
        editForm.elements.fullName.value = user.fullName;
        document.getElementById('editEmail').value = user.email;
        editForm.elements.phone.value = user.phone ?? '';
        editForm.elements.role.value = user.role;
        editForm.elements.active.checked = user.active;
        // Citizens stay citizens, and staff can't become citizens (the API refuses both).
        [...editForm.elements.role.options].forEach(option => option.disabled =
            (user.role === 'CITIZEN') !== (option.value === 'CITIZEN'));
        document.getElementById('roleHint').classList.toggle('d-none', user.role === 'CITIZEN');
        showAssignments();
        editModal.show();
    }

    Admin.handle(editForm, data => Api.put(`/api/v1/admin/users/${editing.id}`, data), saved => {
        editing = saved;
        Admin.toast('Saved.');
        showAssignments();
        loadUsers();
    });

    // ------------------------------------------------------------------ assignments
    async function showAssignments() {
        const section = document.getElementById('assignmentSection');
        const assigned = ASSIGNED_ROLES.includes(editing.role);
        section.classList.toggle('d-none', !assigned);
        if (!assigned) return;

        const isHead = editing.role === 'DEPARTMENT_HEAD';
        document.getElementById('wardChoice').classList.toggle('d-none', isHead);
        assignmentForm.elements.wardId.disabled = isHead;   // a head covers every ward: send no ward
        assignmentForm.elements.userId.value = editing.id;
        Admin.clearErrors(assignmentForm);

        const list = document.getElementById('assignmentList');
        const assignments = await Api.get(`/api/v1/admin/staff-assignments?userId=${editing.id}`);
        list.innerHTML = assignments.map(a => `
            <li class="list-group-item d-flex justify-content-between align-items-center px-0 ${a.active ? '' : 'text-muted'}">
                <span>${Api.escape(a.departmentName)} · ${a.wardNo == null ? 'every ward' : `Ward No. ${a.wardNo}`}
                    <span class="small text-muted">(${ASSIGNMENT_LABEL[a.role]}${a.active ? '' : ', switched off'})</span></span>
                ${a.active ? `<button type="button" class="btn btn-link btn-sm text-danger p-0 js-remove" data-id="${a.id}">Remove</button>` : ''}
            </li>`).join('') || '<li class="list-group-item px-0 text-muted small">No wards or departments yet: this person receives no complaints.</li>';
        list.querySelectorAll('.js-remove').forEach(button => button.addEventListener('click', async () => {
            try {
                await Api.delete(`/api/v1/admin/staff-assignments/${button.dataset.id}`);
                Admin.toast('Assignment removed.');
                showAssignments();
            } catch (error) {
                Admin.toast(error.message, true);
            }
        }));
    }

    Admin.handle(assignmentForm, data => Api.post('/api/v1/admin/staff-assignments', data), () => {
        Admin.toast('Assignment added.');
        assignmentForm.elements.departmentId.value = '';
        showAssignments();
    });

    async function loadChoices() {
        [wards, departments] = await Promise.all([
            Api.get('/api/v1/admin/wards'), Api.get('/api/v1/admin/departments')]);
        Admin.options(assignmentForm.elements.wardId, wards.filter(w => w.active), w => w.id, w => `Ward No. ${w.wardNo}`);
        Admin.options(assignmentForm.elements.departmentId, departments.filter(d => d.active), d => d.id, d => d.name);
    }

    loadUsers().catch(e => Admin.toast(e.message, true));
    loadChoices().catch(e => Admin.toast(e.message, true));
})();
