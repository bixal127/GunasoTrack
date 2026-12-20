// Filing a complaint (templates/citizen/file.html).
(() => {
    const MAX_PHOTOS = 5;
    const MAX_BYTES = 5 * 1024 * 1024;
    const TYPES = ['image/jpeg', 'image/png', 'image/webp'];

    const form = document.getElementById('fileForm');
    const photoInput = document.getElementById('photos');
    const photoError = document.getElementById('photoError');
    const preview = document.getElementById('photoPreview');

    // One key for this page: if "Submit" is pressed twice or the request is retried after a dropped connection,
    // the server returns the complaint it already filed instead of filing it again.
    const idempotencyKey = crypto.randomUUID?.()
        ?? [...crypto.getRandomValues(new Uint8Array(16))].map(b => b.toString(16).padStart(2, '0')).join('');

    async function loadChoices() {
        const [categories, wards] = await Promise.all([
            Api.get('/api/v1/public/categories'), Api.get('/api/v1/public/wards')]);
        Forms.options(form.elements.categoryId, categories, c => c.id, c => `${c.name} (${c.departmentName})`);
        Forms.options(form.elements.wardId, wards, w => w.id, w => `Ward No. ${w.wardNo}`);
    }

    /** Checked in the browser for quick feedback; the server checks again (including the real file type). */
    function photoProblem(files) {
        if (files.length > MAX_PHOTOS) return `Choose at most ${MAX_PHOTOS} photos.`;
        const wrongType = files.find(f => !TYPES.includes(f.type));
        if (wrongType) return `${wrongType.name} is not a JPEG, PNG or WebP image.`;
        const tooBig = files.find(f => f.size > MAX_BYTES);
        if (tooBig) return `${tooBig.name} is larger than 5 MB.`;
        return null;
    }

    photoInput.addEventListener('change', () => {
        const files = [...photoInput.files];
        const problem = photoProblem(files);
        photoError.textContent = problem ?? '';
        photoError.classList.toggle('d-none', !problem);
        photoInput.classList.toggle('is-invalid', !!problem);
        preview.querySelectorAll('img').forEach(img => URL.revokeObjectURL(img.src));
        preview.innerHTML = '';
        if (problem) return;
        for (const file of files) {
            const img = document.createElement('img');
            img.src = URL.createObjectURL(file);
            img.alt = file.name;
            img.className = 'photo-thumb';
            preview.appendChild(img);
        }
    });

    Forms.handle(form, data => {
        const files = [...photoInput.files];
        const problem = photoProblem(files);
        if (problem) {
            return Promise.reject(Object.assign(new Error(problem), { problem: null }));
        }
        const body = new FormData();
        body.append('complaint', new Blob([JSON.stringify(data)], { type: 'application/json' }));
        files.forEach(file => body.append('photos', file));
        return Api.post('/api/v1/complaints', body, { 'Idempotency-Key': idempotencyKey });
    }, filed => {
        window.location.href = `/complaints/${filed.id}?filed`;
    });

    // ------------------------------------------------------------------ already reported?

    // Once a category and ward are chosen, recent open complaints there whose titles share words with this one.
    // The citizen can follow one instead of filing the same problem again; they can still file if it's different.
    const similarBox = document.getElementById('similarBox');
    const e = Api.escape;
    let similarTimer;
    let lastQuery = '';

    function similarItem(s) {
        let action;
        if (s.yours) action = '<span class="badge text-bg-light border">You filed this</span>';
        else if (s.following) action = '<span class="badge text-bg-success">You follow this</span>';
        else action = `<button class="btn btn-outline-primary btn-sm" type="button" data-follow="${s.id}">
                           This is my problem too</button>`;
        return `
            <li class="list-group-item d-flex flex-wrap justify-content-between align-items-center gap-2">
                <div>
                    <div class="fw-semibold">${e(s.title)}</div>
                    <div class="small text-muted"><a class="ticket-no" href="/track/${e(s.ticketNo)}" target="_blank"
                        rel="noopener">${e(s.ticketNo)}</a> · ${e(s.statusLabel)} · filed ${Forms.dateTime(s.createdAt)}
                        · ${s.people} ${s.people === 1 ? 'person' : 'people'}</div>
                </div>
                ${action}
            </li>`;
    }

    async function checkSimilar() {
        const categoryId = form.elements.categoryId.value;
        const wardId = form.elements.wardId.value;
        const title = form.elements.title.value.trim();
        const query = `${categoryId}|${wardId}|${title}`;
        if (query === lastQuery) return;
        lastQuery = query;
        if (!categoryId || !wardId) {
            setSimilar('');
            return;
        }
        try {
            const found = await Api.get(`/api/v1/complaints/similar?categoryId=${categoryId}&wardId=${wardId}`
                + `&q=${encodeURIComponent(title)}`);
            if (query !== lastQuery) return;   // the citizen kept typing
            setSimilar(found.length ? `
                <div class="border rounded p-3 bg-body-tertiary">
                    <p class="small fw-semibold mb-2"><i class="bi bi-people me-1" aria-hidden="true"></i>
                        Already reported? These were filed in the last 48 hours in the same ward:</p>
                    <ul class="list-group mb-2">${found.map(similarItem).join('')}</ul>
                    <p class="small text-muted mb-0">If one of them is your problem, follow it to get its updates.
                        Otherwise carry on below.</p>
                </div>` : '');
        } catch {
            setSimilar('');   // only a helper: filing still works
        }
    }

    /** Empty: hidden, so it doesn't leave a gap in the form. */
    function setSimilar(html) {
        similarBox.innerHTML = html;
        similarBox.classList.toggle('d-none', !html);
    }

    /** Empty: hidden, so it doesn't leave a gap in the form. */
    function setSimilar(html) {
        similarBox.innerHTML = html;
        similarBox.classList.toggle('d-none', !html);
    }

    function scheduleCheck() {
        clearTimeout(similarTimer);
        similarTimer = setTimeout(checkSimilar, 400);
    }

    form.elements.categoryId.addEventListener('change', scheduleCheck);
    form.elements.wardId.addEventListener('change', scheduleCheck);
    form.elements.title.addEventListener('input', scheduleCheck);

    similarBox.addEventListener('click', async event => {
        const button = event.target.closest('[data-follow]');
        if (!button) return;
        button.disabled = true;
        try {
            const result = await Api.post(`/api/v1/complaints/${button.dataset.follow}/follow`);
            setSimilar(`
                <div class="alert alert-success mb-0">
                    <strong>You now follow ${e(result.ticketNo)}.</strong> You'll be notified of its updates, so there
                    is no need to file it again. ${result.people} people have reported this problem.
                    <div class="mt-2"><a class="btn btn-success btn-sm" href="/complaints/mine">Go to my complaints</a></div>
                </div>`);
        } catch (error) {
            button.disabled = false;
            Forms.toast(error.message, true);
        }
    });

    loadChoices().catch(error => Forms.toast(error.message, true));
})();
