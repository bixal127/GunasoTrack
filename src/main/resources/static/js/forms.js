/*
 * Form and display helpers shared by page scripts: reading forms, showing ProblemDetail field errors, toasts,
 * dates in Nepal time and badges. Uses Api from api.js.
 */
const Forms = (() => {

    /**
     * Reads a form into a plain object. Numbers, checkboxes and empty values get sensible types, and dotted names
     * become nested objects ("sla.priority" -> { sla: { priority } }).
     * An input with data-scale="60" is multiplied before sending (hours typed, minutes sent).
     */
    function read(form) {
        const data = {};
        for (const el of form.elements) {
            if (!el.name || el.disabled) continue;
            let value;
            if (el.type === 'checkbox') value = el.checked;
            else if (el.value === '') value = null;
            else if (el.type === 'number') value = Math.round(Number(el.value) * Number(el.dataset.scale || 1));
            else if (el.dataset.type === 'number') value = Number(el.value);   // for example a <select> of ids
            else value = el.value.trim();

            const path = el.name.split('.');
            let target = data;
            path.slice(0, -1).forEach(key => target = (target[key] ??= {}));
            target[path.at(-1)] = value;
        }
        return data;
    }

    /** Clears earlier error marks on a form. */
    function clearErrors(form) {
        form.querySelectorAll('.is-invalid').forEach(el => el.classList.remove('is-invalid'));
        form.querySelectorAll('.js-field-error').forEach(el => el.remove());
        form.querySelector('.js-form-error')?.classList.add('d-none');
    }

    /**
     * Shows an API error on a form: each field listed in the ProblemDetail's "errors" is marked under its input
     * (nested names such as "sla.resolutionMinutes" match the input of the same name); the overall message goes into
     * the form's .js-form-error box.
     */
    function showErrors(form, error) {
        clearErrors(form);
        let placed = false;
        for (const fieldError of error.problem?.errors ?? []) {
            const input = form.querySelector(`[name="${CSS.escape(fieldError.field)}"]`);
            if (!input) continue;
            input.classList.add('is-invalid');
            const note = document.createElement('div');
            note.className = 'invalid-feedback js-field-error';
            note.textContent = fieldError.message;
            input.insertAdjacentElement('afterend', note);
            placed = true;
        }
        const box = form.querySelector('.js-form-error');
        if (box) {
            box.textContent = placed ? 'Please fix the highlighted fields.' : error.message;
            box.classList.remove('d-none');
        } else if (!placed) {
            toast(error.message, true);
        }
    }

    /**
     * Sends a form: disables its submit button while waiting, shows errors on failure,
     * and calls onSuccess with the response.
     */
    function handle(form, send, onSuccess) {
        form.addEventListener('submit', async event => {
            event.preventDefault();
            const button = form.querySelector('[type="submit"]');
            button && (button.disabled = true);
            clearErrors(form);
            try {
                onSuccess(await send(read(form)));
            } catch (error) {
                showErrors(form, error);
            } finally {
                button && (button.disabled = false);
            }
        });
    }

    /** A short message at the bottom of the screen. */
    function toast(message, isError = false) {
        let holder = document.getElementById('toastHolder');
        if (!holder) {
            holder = document.createElement('div');
            holder.id = 'toastHolder';
            holder.className = 'toast-container position-fixed bottom-0 end-0 p-3';
            document.body.appendChild(holder);
        }
        const el = document.createElement('div');
        el.className = `toast align-items-center border-0 text-bg-${isError ? 'danger' : 'success'}`;
        el.setAttribute('role', isError ? 'alert' : 'status');
        el.innerHTML = `<div class="d-flex"><div class="toast-body">${Api.escape(message)}</div>
            <button type="button" class="btn-close btn-close-white me-2 m-auto" data-bs-dismiss="toast" aria-label="Close"></button></div>`;
        holder.appendChild(el);
        new bootstrap.Toast(el, { delay: 4000 }).show();
        el.addEventListener('hidden.bs.toast', () => el.remove());
    }

    /** 0 -> "0 min", 90 -> "1 h 30 min", 840 -> "14 h". */
    function duration(minutes) {
        const h = Math.floor(minutes / 60), m = minutes % 60;
        return [h ? `${h} h` : '', m ? `${m} min` : ''].filter(Boolean).join(' ') || '0 min';
    }

    /** ISO instant -> date and time in Nepal. */
    function dateTime(iso) {
        return iso ? new Date(iso).toLocaleString('en-GB', {
            timeZone: 'Asia/Kathmandu', day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit'
        }) : '';
    }

    function statusBadge(active) {
        return active
            ? '<span class="badge bg-success-subtle text-success-emphasis">Active</span>'
            : '<span class="badge text-bg-secondary">Inactive</span>';
    }

    function priorityBadge(priority) {
        const style = { HIGH: 'danger', MEDIUM: 'warning', LOW: 'secondary' }[priority] || 'secondary';
        return `<span class="badge text-bg-${style}">${Api.escape(priority)}</span>`;
    }

    /** Fills a <select> with options; keeps a first "placeholder" option if the select has one. */
    function options(select, items, value, label, selected) {
        const keep = select.querySelector('option[value=""]');
        select.innerHTML = '';
        keep && select.appendChild(keep);
        for (const item of items) {
            const option = new Option(label(item), value(item));
            option.selected = selected != null && String(value(item)) === String(selected);
            select.appendChild(option);
        }
    }

    /** A complaint's status, coloured by how far along it is. */
    function complaintBadge(status, label) {
        const colour = {
            NEW: 'primary', ASSIGNED: 'info', IN_PROGRESS: 'info', ON_HOLD: 'warning', REOPENED: 'warning',
            RESOLVED: 'success', CLOSED: 'secondary', REJECTED: 'danger', MERGED: 'secondary'
        }[status] ?? 'secondary';
        return `<span class="badge text-bg-${colour}">${Api.escape(label)}</span>`;
    }

    /** How a complaint is doing against its deadline. */
    /** Nothing when no deadline applies (a rejected or merged complaint). */
    function slaBadge(slaStatus, label) {
        if (!slaStatus) return '';
        const colour = { ON_TRACK: 'success', MET: 'success', AT_RISK: 'warning', BREACHED: 'danger', MISSED: 'danger' }[slaStatus] ?? 'secondary';
        return `<span class="badge rounded-pill bg-${colour}-subtle text-${colour}-emphasis border border-${colour}-subtle">${Api.escape(label)}</span>`;
    }

    /** Shown from level 2 (overdue, sent to the department head), as the brief asks; level 1 is a reminder only. */
    function escalationBadge(level) {
        if (!level || level < 2) return '';
        return `<span class="badge rounded-pill bg-danger"><i class="bi bi-arrow-up-circle" aria-hidden="true"></i> Escalated</span>`;
    }

    return { read, handle, showErrors, clearErrors, toast, duration, dateTime, statusBadge, priorityBadge, options, complaintBadge, slaBadge, escalationBadge };
})();
