// Office hours and holidays administration (templates/admin/calendar.html).
(() => {
    // The week is shown from Sunday, as it is in Nepal; the API numbers days ISO-style (1 = Monday ... 7 = Sunday).
    const WEEK_ORDER = [7, 1, 2, 3, 4, 5, 6];
    const hoursForm = document.getElementById('hoursForm');
    const hourRows = document.getElementById('hourRows');

    const hhmm = time => time ? time.substring(0, 5) : '';

    async function loadHours() {
        const days = await Api.get('/api/v1/admin/office-hours');
        days.sort((a, b) => WEEK_ORDER.indexOf(a.dayOfWeek) - WEEK_ORDER.indexOf(b.dayOfWeek));
        hourRows.innerHTML = days.map(d => `
            <tr data-day="${d.dayOfWeek}">
                <th scope="row" class="fw-normal">${Api.escape(d.dayName)}</th>
                <td><input class="form-check-input js-working" type="checkbox" ${d.working ? 'checked' : ''}
                           aria-label="${Api.escape(d.dayName)} is a working day"></td>
                <td><input class="form-control form-control-sm js-open" type="time" value="${hhmm(d.openTime)}"
                           aria-label="${Api.escape(d.dayName)} opening time" ${d.working ? '' : 'disabled'}></td>
                <td><input class="form-control form-control-sm js-close" type="time" value="${hhmm(d.closeTime)}"
                           aria-label="${Api.escape(d.dayName)} closing time" ${d.working ? '' : 'disabled'}></td>
            </tr>`).join('');
        hourRows.querySelectorAll('.js-working').forEach(box => box.addEventListener('change', () => {
            const row = box.closest('tr');
            row.querySelector('.js-open').disabled = !box.checked;
            row.querySelector('.js-close').disabled = !box.checked;
            if (box.checked && !row.querySelector('.js-open').value) {
                row.querySelector('.js-open').value = '10:00';
                row.querySelector('.js-close').value = '17:00';
            }
        }));
    }

    // This form is a table of seven days, so it is read by hand rather than with Admin.read.
    hoursForm.addEventListener('submit', async event => {
        event.preventDefault();
        Admin.clearErrors(hoursForm);
        const days = [...hourRows.querySelectorAll('tr')].map(row => {
            const working = row.querySelector('.js-working').checked;
            return {
                dayOfWeek: Number(row.dataset.day),
                working,
                openTime: working ? row.querySelector('.js-open').value || null : null,
                closeTime: working ? row.querySelector('.js-close').value || null : null
            };
        });
        try {
            await Api.put('/api/v1/admin/office-hours', { days });
            Admin.toast('Office hours saved.');
            loadHours();
        } catch (error) {
            Admin.showErrors(hoursForm, error);
        }
    });

    // ------------------------------------------------------------------ holidays
    const yearSelect = document.getElementById('holidayYear');
    const thisYear = new Date().getFullYear();
    for (const year of [thisYear - 1, thisYear, thisYear + 1, thisYear + 2]) {
        yearSelect.add(new Option(year, year, false, year === thisYear));
    }
    yearSelect.addEventListener('change', () => loadHolidays());

    async function loadHolidays() {
        const holidays = await Api.get(`/api/v1/admin/holidays?year=${yearSelect.value}`);
        const rows = document.getElementById('holidayRows');
        rows.innerHTML = holidays.map(h => `
            <tr>
                <td class="text-nowrap">${new Date(h.date + 'T00:00:00').toLocaleDateString('en-GB',
                    { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })}</td>
                <td>${Api.escape(h.name)}</td>
                <td class="text-end"><button type="button" class="btn btn-link btn-sm text-danger p-0 js-delete"
                    aria-label="Delete ${Api.escape(h.name)}">Delete</button></td>
            </tr>`).join('') || `<tr><td colspan="3" class="text-muted small">No holidays in ${yearSelect.value}.</td></tr>`;
        rows.querySelectorAll('.js-delete').forEach((button, i) => button.addEventListener('click', async () => {
            if (!confirm(`Delete the holiday "${holidays[i].name}"?`)) return;
            try {
                await Api.delete(`/api/v1/admin/holidays/${holidays[i].id}`);
                Admin.toast('Holiday deleted.');
                loadHolidays();
            } catch (error) {
                Admin.toast(error.message, true);
            }
        }));
    }

    const holidayForm = document.getElementById('holidayForm');
    Admin.handle(holidayForm, data => Api.post('/api/v1/admin/holidays', data), holiday => {
        holidayForm.reset();
        Admin.toast(`${holiday.name} added.`);
        const year = holiday.date.substring(0, 4);
        if (![...yearSelect.options].some(o => o.value === year)) yearSelect.add(new Option(year, year));
        yearSelect.value = year;
        loadHolidays();
    });

    loadHours().catch(e => Admin.toast(e.message, true));
    loadHolidays().catch(e => Admin.toast(e.message, true));
})();
