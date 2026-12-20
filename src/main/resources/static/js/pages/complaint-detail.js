// One complaint, as its reporter or a staff member sees it (templates/complaint/detail.html).
(() => {
    const id = document.getElementById('complaint').dataset.id;
    const content = document.getElementById('content');
    const e = Api.escape;

    function photos(list) {
        if (!list.length) return '<p class="small text-muted mb-0">No photos.</p>';
        return `<div class="d-flex flex-wrap gap-2">${list.map(p => `
            <a href="${p.url}" target="_blank" rel="noopener" title="${e(p.name)}">
                <img class="photo-thumb" src="${p.url}" alt="Photo: ${e(p.name)}" loading="lazy"></a>`).join('')}</div>`;
    }

    function timeline(entries) {
        return `<ol class="timeline small mb-0">${entries.map(h => `
            <li><strong>${e(h.actionLabel)}</strong> · ${e(h.statusLabel)}
                <div class="text-muted">${Forms.dateTime(h.at)}</div>
                ${h.note ? `<div>${e(h.note)}</div>` : ''}</li>`).join('')}</ol>`;
    }

    /** Only in the staff view: who reported it and who is responsible. */
    function staffCard(staff) {
        if (!staff) return '';
        return `
            <div class="card border-0 shadow-sm mb-4"><div class="card-body">
                <h2 class="h6 fw-bold">For municipal staff</h2>
                <dl class="row small mb-0">
                    <dt class="col-5">Reported by</dt><dd class="col-7">${e(staff.reporterName)}</dd>
                    <dt class="col-5">Email</dt><dd class="col-7">${e(staff.reporterEmail)}</dd>
                    <dt class="col-5">Phone</dt><dd class="col-7">${e(staff.reporterPhone ?? '–')}</dd>
                    <dt class="col-5">Responsible officer</dt><dd class="col-7">${e(staff.assignedOfficerName ?? 'Not assigned yet')}</dd>
                    <dt class="col-5">Field staff</dt><dd class="col-7">${e(staff.assignedStaffName ?? '–')}</dd>
                </dl>
            </div></div>`;
    }

    function render(c) {
        document.title = `${c.ticketNo} · GunasoTrack`;
        content.innerHTML = `
            <div class="d-flex flex-wrap align-items-center gap-2 mb-1">
                <span class="ticket-no fw-semibold text-muted">${e(c.ticketNo)}</span>
                ${Forms.complaintBadge(c.status, c.statusLabel)}
                ${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)}
            </div>
            <h1 class="h4 fw-bold mb-3">${e(c.title)}</h1>
            <div class="row g-4">
                <div class="col-lg-8">
                    <div class="card border-0 shadow-sm mb-4"><div class="card-body">
                        <dl class="row small mb-3">
                            <dt class="col-sm-4">Problem</dt><dd class="col-sm-8">${e(c.categoryName)}</dd>
                            <dt class="col-sm-4">Department</dt><dd class="col-sm-8">${e(c.departmentName)}</dd>
                            <dt class="col-sm-4">Ward</dt><dd class="col-sm-8">Ward No. ${c.wardNo}</dd>
                            <dt class="col-sm-4">Where</dt><dd class="col-sm-8">${e(c.locationText)}</dd>
                            <dt class="col-sm-4">Filed</dt><dd class="col-sm-8">${Forms.dateTime(c.createdAt)}</dd>
                        </dl>
                        <h2 class="h6 fw-bold">Description</h2>
                        <p class="mb-0" style="white-space: pre-line">${e(c.description)}</p>
                    </div></div>
                    <div class="card border-0 shadow-sm"><div class="card-body">
                        <h2 class="h6 fw-bold">Photos</h2>
                        ${photos(c.photos)}
                    </div></div>
                </div>
                <div class="col-lg-4">
                    ${staffCard(c.staff)}
                    <div class="card border-0 shadow-sm mb-4"><div class="card-body">
                        <h2 class="h6 fw-bold">Deadlines</h2>
                        <dl class="row small mb-0">
                            <dt class="col-6">First response by</dt><dd class="col-6">${Forms.dateTime(c.firstResponseDueAt)}</dd>
                            <dt class="col-6">Fixed by</dt><dd class="col-6">${Forms.dateTime(c.resolutionDueAt)}</dd>
                        </dl>
                        <div class="form-text">Set by the ${e(c.categoryName)} rules (version ${c.slaRuleVersion}) when it was filed.</div>
                    </div></div>
                    <div class="card border-0 shadow-sm"><div class="card-body">
                        <h2 class="h6 fw-bold">History</h2>
                        ${timeline(c.timeline)}
                    </div></div>
                </div>
            </div>`;

        if (new URLSearchParams(location.search).has('filed')) {
            document.getElementById('filedTicket').textContent = c.ticketNo;
            document.getElementById('filedNotice').classList.remove('d-none');
        }
    }

    Api.get(`/api/v1/complaints/${id}`)
        .then(render)
        .catch(error => content.innerHTML = `<div class="alert alert-danger">${e(error.message)}</div>`);
})();
