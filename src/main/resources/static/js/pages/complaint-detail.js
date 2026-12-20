// One complaint, as its reporter or a staff member sees it (templates/complaint/detail.html).
// Three calls: the complaint, what this user may do now (buttons), and the comments. The server decides
// everything; this script only shows it.
(() => {
    const id = document.getElementById('complaint').dataset.id;
    const content = document.getElementById('content');
    const e = Api.escape;

    let allowed = null;   // the last /allowed-actions answer, kept for its version and assignees

    function photos(list) {
        if (!list.length) return '<p class="small text-muted mb-0">No photos.</p>';
        return `<div class="d-flex flex-wrap gap-2">${list.map(p => `
            <a href="${p.url}" target="_blank" rel="noopener" title="${e(p.name)}">
                <img class="photo-thumb" src="${p.url}" alt="Photo: ${e(p.name)}" loading="lazy"></a>`).join('')}</div>`;
    }

    function timeline(entries) {
        return `<ol class="timeline small mb-0">${entries.map(h => `
            <li><strong>${e(h.actionLabel)}</strong> · ${e(h.statusLabel)}
                <div class="text-muted">${Forms.dateTime(h.at)} · ${e(h.by)}</div>
                ${h.note ? `<div style="white-space: pre-line">${e(h.note)}</div>` : ''}
                ${h.details ? `<div class="text-muted fst-italic">${e(h.details)}</div>` : ''}</li>`).join('')}</ol>`;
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

    // ------------------------------------------------------------------ actions

    /** The "What next" card: one button per allowed action; a button opens a short form under the buttons. */
    function actionsCard() {
        if (!allowed || !allowed.actions.length) return '';
        return `
            <div class="card border-0 shadow-sm mb-4" id="whatNext"><div class="card-body">
                <h2 class="h6 fw-bold">What next</h2>
                <div class="d-flex flex-wrap gap-2" id="actionButtons">
                    ${allowed.actions.map(a => `<button type="button" class="btn btn-sm ${buttonStyle(a.action)}"
                        data-action="${a.action}">${e(a.label)}</button>`).join('')}
                </div>
                <form id="actionForm" class="mt-3 d-none" novalidate></form>
            </div></div>`;
    }

    function buttonStyle(action) {
        if (['REJECT', 'REOPEN'].includes(action)) return 'btn-outline-danger';
        if (['RESOLVE', 'CONFIRM', 'ACCEPT_AND_ASSIGN'].includes(action)) return 'btn-success';
        return 'btn-outline-primary';
    }

    function noteLabel(option) {
        if (option.action === 'RESOLVE') return 'What was done';
        if (option.action === 'REQUEST_RESOLUTION') return 'Message to your officer';
        return option.note === 'REQUIRED' ? 'Reason' : 'Note';
    }

    function openActionForm(option) {
        const form = document.getElementById('actionForm');
        const assignees = allowed.assignees;
        form.innerHTML = `
            <h3 class="h6">${e(option.label)}</h3>
            ${option.needsAssignee ? (assignees.length ? `
                <div class="mb-2">
                    <label class="form-label small" for="assigneeId">Field staff</label>
                    <select class="form-select form-select-sm" id="assigneeId" name="assigneeId" data-type="number" required>
                        <option value="">Choose…</option>
                        ${assignees.map(a => `<option value="${a.id}">${e(a.name)}</option>`).join('')}
                    </select>
                </div>` : `<div class="alert alert-warning small py-2">No field staff work for this department in
                    this ward. An administrator can add them under Administration › Users.</div>`) : ''}
            ${option.needsParent ? `
                <div class="mb-2">
                    <label class="form-label small" for="parentTicketNo">Ticket number of the main complaint</label>
                    <input class="form-control form-control-sm ticket-no" id="parentTicketNo" name="parentTicketNo"
                           placeholder="GRV-2026-000123" required>
                </div>` : ''}
            ${option.note !== 'NONE' ? `
                <div class="mb-2">
                    <label class="form-label small" for="note">${noteLabel(option)}
                        ${option.note === 'REQUIRED' ? '' : '<span class="text-muted">(optional)</span>'}</label>
                    <textarea class="form-control form-control-sm" id="note" name="note" rows="3" maxlength="1000"
                        ${option.note === 'REQUIRED' ? 'required' : ''}></textarea>
                </div>` : ''}
            <div class="alert alert-danger small py-2 d-none js-form-error" role="alert"></div>
            <div class="d-flex gap-2">
                <button type="submit" class="btn btn-sm btn-primary">${e(option.label)}</button>
                <button type="button" class="btn btn-sm btn-link" id="cancelAction">Cancel</button>
            </div>`;
        form.dataset.action = option.action;
        form.classList.remove('d-none');
        form.querySelector('select, input, textarea')?.focus();
        document.getElementById('cancelAction').addEventListener('click', () => form.classList.add('d-none'));
    }

    async function submitAction(form) {
        const button = form.querySelector('[type="submit"]');
        button.disabled = true;
        Forms.clearErrors(form);
        try {
            const body = { ...Forms.read(form), action: form.dataset.action, version: allowed.version };
            const complaint = await Api.post(`/api/v1/complaints/${id}/transitions`, body);
            Forms.toast(`Done: ${complaint.timeline.at(-1).actionLabel.toLowerCase()}.`);
            await load(complaint);
        } catch (error) {
            Forms.showErrors(form, error);
            if (error.status === 409) {
                // Someone else changed it, or the move isn't possible any more: offer the fresh state.
                form.querySelector('.js-form-error').insertAdjacentHTML('beforeend',
                    ' <button type="button" class="btn btn-sm btn-outline-danger ms-1" id="reloadComplaint">Reload</button>');
                document.getElementById('reloadComplaint').addEventListener('click', () => load());
            }
            button.disabled = false;
        }
    }

    // ------------------------------------------------------------------ comments

    function commentsCard(comments) {
        return `
            <div class="card border-0 shadow-sm mt-4"><div class="card-body">
                <h2 class="h6 fw-bold">Comments</h2>
                ${comments.length ? `<ul class="list-unstyled mb-3">${comments.map(c => `
                    <li class="comment ${c.internal ? 'comment-internal' : ''}">
                        <div class="small text-muted">${e(c.authorName)} · ${Forms.dateTime(c.createdAt)}
                            ${c.internal ? '<span class="badge bg-warning-subtle text-warning-emphasis ms-1">Internal note</span>' : ''}</div>
                        <div style="white-space: pre-line">${e(c.body)}</div>
                    </li>`).join('')}</ul>` : '<p class="small text-muted">No comments yet.</p>'}
                ${allowed?.canComment ? `
                <form id="commentForm" novalidate>
                    <label class="form-label small" for="commentBody">Add a comment</label>
                    <textarea class="form-control form-control-sm mb-2" id="commentBody" name="body" rows="2"
                              maxlength="2000" required></textarea>
                    ${allowed.canWriteInternal ? `
                    <div class="form-check mb-2">
                        <input class="form-check-input" type="checkbox" id="internal" name="internal">
                        <label class="form-check-label small" for="internal">Internal note: only staff will see it</label>
                    </div>` : ''}
                    <div class="alert alert-danger small py-2 d-none js-form-error" role="alert"></div>
                    <button type="submit" class="btn btn-sm btn-outline-primary">Post comment</button>
                </form>` : ''}
            </div></div>`;
    }

    // ------------------------------------------------------------------ feedback (after closing)

    const RATINGS = ["Very poor", "Poor", "OK", "Good", "Very good"];

    function stars(n) {
        return `<span class="text-warning" aria-hidden="true">${"<i class=\"bi bi-star-fill\"></i>".repeat(n)}${"<i class=\"bi bi-star\"></i>".repeat(5 - n)}</span>`;
    }

    /** The citizen's rating once given; the form while they may still give it; nothing otherwise. */
    function feedbackCard(c) {
        if (c.feedback) {
            return `
                <div class="card border-0 shadow-sm mt-4"><div class="card-body">
                    <h2 class="h6 fw-bold">Citizen rating</h2>
                    <p class="mb-1">${stars(c.feedback.rating)} <span class="small">${c.feedback.rating} out of 5: ${RATINGS[c.feedback.rating - 1]}</span></p>
                    ${c.feedback.comment ? `<p class="small mb-1" style="white-space: pre-line">${e(c.feedback.comment)}</p>` : ""}
                    <div class="small text-muted">Given ${Forms.dateTime(c.feedback.createdAt)}</div>
                </div></div>`;
        }
        if (!c.canGiveFeedback) return "";
        return `
            <div class="card border-0 shadow-sm mt-4 border-start border-4 border-warning"><div class="card-body">
                <h2 class="h6 fw-bold">How did we do?</h2>
                <p class="small text-muted">Your complaint is closed. Rate the service once; the department reads every rating.</p>
                <form id="feedbackForm" novalidate>
                    <fieldset class="mb-2">
                        <legend class="form-label small mb-1">Rating</legend>
                        <div class="d-flex flex-wrap gap-1 rating-choice">
                            ${RATINGS.map((label, i) => `
                            <input class="btn-check" type="radio" name="rating" id="rating${i + 1}" value="${i + 1}">
                            <label class="btn btn-sm btn-outline-warning text-body" for="rating${i + 1}">${i + 1} ★<span class="d-none d-sm-inline"> ${label}</span></label>`).join("")}
                        </div>
                    </fieldset>
                    <label class="form-label small" for="feedbackComment">Comment (optional)</label>
                    <textarea class="form-control form-control-sm mb-2" id="feedbackComment" name="comment" rows="2" maxlength="1000"></textarea>
                    <div class="alert alert-danger small py-2 d-none js-form-error" role="alert"></div>
                    <button type="submit" class="btn btn-sm btn-primary">Send rating</button>
                </form>
            </div></div>`;
    }

    // ------------------------------------------------------------------ SLA countdown

    /**
     * The running deadline as a bar and a sentence: time left, overdue, or paused. The server works out the
     * figures in office time (BusinessTimeCalculator); the page reloads them every minute.
     */
    function slaClock(c) {
        const s = c.sla;
        if (!s) {
            return c.slaStatus
                ? `<p class="small mb-2">Outcome: ${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)}</p>`
                : '<p class="small text-muted mb-2">No deadline applies any more.</p>';
        }
        const colour = { ON_TRACK: 'success', AT_RISK: 'warning', BREACHED: 'danger' }[c.slaStatus] ?? 'secondary';
        const kind = s.officeHoursOnly ? 'office time' : 'time';
        let text;
        if (s.paused) text = `Clock stopped while on hold (${Forms.duration(Math.max(s.workingMinutesLeft, 0))} of ${kind} left).`;
        else if (s.workingMinutesLeft >= 0) text = `${Forms.duration(s.workingMinutesLeft)} of ${kind} left.`;
        else text = `Overdue by ${Forms.duration(-s.workingMinutesLeft)} of ${kind}.`;
        return `
            <div class="small fw-semibold">${e(s.deadline)} due ${Forms.dateTime(s.dueAt)}</div>
            <div class="progress my-1" role="progressbar" aria-label="Share of the time used"
                 aria-valuenow="${Math.min(s.percentUsed, 100)}" aria-valuemin="0" aria-valuemax="100" style="height: .5rem">
                <div class="progress-bar bg-${colour}" style="width: ${Math.min(s.percentUsed, 100)}%"></div>
            </div>
            <p class="small mb-2">${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)} ${text}</p>`;
    }

    /** Every minute, refresh the countdown only (not the whole page, so a half-written form is left alone). */
    setInterval(async () => {
        const holder = document.getElementById('slaClock');
        if (!holder || document.hidden) return;
        try {
            holder.innerHTML = slaClock(await Api.get(`/api/v1/complaints/${id}`));
        } catch {
            // Keep the last figures; the next full reload will show any problem.
        }
    }, 60_000);

    // ------------------------------------------------------------------ page

    function render(c, comments) {
        document.title = `${c.ticketNo} · GunasoTrack`;
        content.innerHTML = `
            <div class="d-flex flex-wrap align-items-center gap-2 mb-1">
                <span class="ticket-no fw-semibold text-muted">${e(c.ticketNo)}</span>
                ${Forms.complaintBadge(c.status, c.statusLabel)}
                ${Forms.slaBadge(c.slaStatus, c.slaStatusLabel)}
                ${Forms.escalationBadge(c.escalationLevel)}
            </div>
            <h1 class="h4 fw-bold mb-3">${e(c.title)}</h1>
            ${allowed?.actions.length ? `<a class="btn btn-sm btn-primary d-lg-none mb-3" href="#whatNext">
                What next (${allowed.actions.length})</a>` : ''}
            ${c.parentTicketNo ? `<div class="alert alert-info small">This complaint was merged into
                <a class="ticket-no" href="/track/${e(c.parentTicketNo)}">${e(c.parentTicketNo)}</a>, which reports the
                same problem. It closes when that one does.</div>` : ''}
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
                    ${feedbackCard(c)}
                    ${commentsCard(comments)}
                </div>
                <div class="col-lg-4">
                    ${actionsCard()}
                    ${staffCard(c.staff)}
                    <div class="card border-0 shadow-sm mb-4"><div class="card-body">
                        <h2 class="h6 fw-bold">Deadlines</h2>
                        <div id="slaClock">${slaClock(c)}</div>
                        <dl class="row small mb-0">
                            <dt class="col-6">First response by</dt><dd class="col-6">${Forms.dateTime(c.firstResponseDueAt)}</dd>
                            <dt class="col-6">Fixed by</dt><dd class="col-6">${Forms.dateTime(c.resolutionDueAt)}</dd>
                        </dl>
                        <div class="form-text">Set by the ${e(c.categoryName)} rules (version ${c.slaRuleVersion})${!c.sla ? "." : ","}
                            ${!c.sla ? '' : c.sla.officeHoursOnly
                                ? 'counted in office hours only: nights, days off and holidays don\'t count.'
                                : 'counted around the clock.'}</div>
                    </div></div>
                    <div class="card border-0 shadow-sm"><div class="card-body">
                        <h2 class="h6 fw-bold">History</h2>
                        ${timeline(c.timeline)}
                    </div></div>
                </div>
            </div>`;

        document.querySelectorAll('#actionButtons [data-action]').forEach(button => button.addEventListener('click',
            () => openActionForm(allowed.actions.find(a => a.action === button.dataset.action))));
        document.getElementById('actionForm')?.addEventListener('submit', event => {
            event.preventDefault();
            submitAction(event.target);
        });
        const feedbackForm = document.getElementById('feedbackForm');
        if (feedbackForm) {
            // Forms.read doesn't know radio buttons, so the chosen rating is read here.
            Forms.handle(feedbackForm, data => Api.post(`/api/v1/complaints/${id}/feedback`, {
                rating: Number(feedbackForm.querySelector('[name="rating"]:checked')?.value) || null,
                comment: data.comment
            }), () => { Forms.toast('Thank you for your rating.'); load(); });
        }
        const commentForm = document.getElementById('commentForm');
        if (commentForm) {
            Forms.handle(commentForm, data => Api.post(`/api/v1/complaints/${id}/comments`, data), () => load());
        }

        if (new URLSearchParams(location.search).has('filed')) {
            document.getElementById('filedTicket').textContent = c.ticketNo;
            document.getElementById('filedNotice').classList.remove('d-none');
            history.replaceState(null, '', location.pathname);   // show it once, not after every reload
        }
    }

    /** Loads (or reloads) everything. After a transition the complaint itself is already known. */
    async function load(complaint) {
        try {
            const [c, actions, comments] = await Promise.all([
                complaint ?? Api.get(`/api/v1/complaints/${id}`),
                Api.get(`/api/v1/complaints/${id}/allowed-actions`),
                Api.get(`/api/v1/complaints/${id}/comments`)]);
            allowed = actions;
            render(c, comments);
        } catch (error) {
            content.innerHTML = `<div class="alert alert-danger">${e(error.message)}</div>`;
        }
    }

    load();
})();
