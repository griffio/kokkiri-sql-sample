// HTMX by default refuses to swap 4xx responses; our validation and auth errors
// arrive as 400/401 fragments (with HX-Retarget headers), so opt those in.
document.body.addEventListener('htmx:beforeOnLoad', function (evt) {
    var status = evt.detail.xhr.status;
    if (status === 400 || status === 401) {
        evt.detail.shouldSwap = true;
        evt.detail.isError = false;
    }
});
