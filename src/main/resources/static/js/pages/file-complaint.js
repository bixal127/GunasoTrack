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

    loadChoices().catch(e => Forms.toast(e.message, true));
})();
