/*
 * Small helper for calling the GunasoTrack REST API (/api/v1) from page scripts.
 * - Sends the session cookie and, for writes, the CSRF token from the <meta> tags in the layout.
 * - Turns error responses (RFC 7807 ProblemDetail) into an Error whose message is the problem's "detail".
 */
const Api = (() => {
    const csrfToken = document.querySelector('meta[name="_csrf"]')?.content;
    const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.content;

    async function request(method, url, body, extraHeaders = {}) {
        const headers = { 'Accept': 'application/json', ...extraHeaders };
        let payload = body;
        if (body !== undefined && !(body instanceof FormData)) {
            headers['Content-Type'] = 'application/json';
            payload = JSON.stringify(body);
        }
        if (method !== 'GET' && csrfToken && csrfHeader) {
            headers[csrfHeader] = csrfToken;
        }

        const response = await fetch(url, { method, headers, body: payload, credentials: 'same-origin' });
        if (response.status === 401) {
            // The session ended: go to the sign-in page.
            window.location.href = '/login';
            throw new Error('Please sign in again.');
        }
        const isJson = (response.headers.get('Content-Type') || '').includes('json');
        const data = isJson ? await response.json() : null;
        if (!response.ok) {
            const error = new Error(data?.detail || data?.title || `Request failed (${response.status}).`);
            error.status = response.status;
            error.problem = data;
            throw error;
        }
        return data;
    }

    /** Escapes text before it is put into innerHTML. */
    function escape(value) {
        return String(value ?? '').replace(/[&<>"']/g, c => ({
            '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
        })[c]);
    }

    return {
        get: url => request('GET', url),
        post: (url, body, headers) => request('POST', url, body, headers),
        put: (url, body) => request('PUT', url, body),
        delete: url => request('DELETE', url),
        escape
    };
})();
