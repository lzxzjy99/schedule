(() => {
    'use strict';
    if (window.top !== window) return;
    const port = browser.runtime.connectNative('qingke_school');
    port.onMessage.addListener(request => {
        let result = 'null';
        try {
            switch (request.op) {
                case 'read': result = globalThis.qingke_reader(request.args); break;
                case 'portal': result = globalThis.qingke_portal(request.args); break;
                case 'semester': result = globalThis.qingke_semester(); break;
                case 'login': result = globalThis.qingke_login(request.args); break;
            }
        } catch (_) { /* Return no page text, stack trace or form data on failure. */ }
        port.postMessage({id: request.id, result: typeof result === 'string' ? result : 'null'});
    });
})();
