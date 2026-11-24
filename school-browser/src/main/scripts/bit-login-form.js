(function (request) {
    'use strict';
    const reply = status => JSON.stringify({status});
    if (location.origin !== 'https://sso.bit.edu.cn' || location.pathname !== '/cas/login') return reply('wrong_page');
    const visible = element => element && !element.disabled && element.getClientRects().length > 0 &&
        getComputedStyle(element).display !== 'none' && getComputedStyle(element).visibility !== 'hidden';
    const description = e => [e.id, e.name, e.getAttribute('placeholder'), e.getAttribute('aria-label')].join(' ');
    const isCode = e => /captcha|verify.?code|validate.?code|check.?code|auth.?code|vcode|rand.?code|验证码/i.test(description(e)) || e.autocomplete === 'one-time-code';
    const passwords = Array.from(document.querySelectorAll('input[type="password"]')).filter(visible);
    if (passwords.length !== 1) return reply('unsupported');
    const password = passwords[0], form = password.closest('form');
    if (!form) return reply('unsupported');
    const inputs = Array.from(form.querySelectorAll('input')).filter(visible);
    const candidates = inputs.filter(e => e !== password && !isCode(e) && ['text','email','tel','number'].includes(e.type));
    const named = candidates.filter(e => e.autocomplete === 'username' || /username|user.?name|account|login.?name|user.?id|学号|账号/i.test(description(e)));
    const account = named.length === 1 ? named[0] : candidates.length === 1 ? candidates[0] : null;
    const codes = inputs.filter(isCode);
    if (!account || codes.length > 1) return reply('unsupported');
    if (request.action === 'inspect') return reply(codes.length ? 'captcha' : 'ready');
    if (request.action !== 'fill' || typeof request.account !== 'string' || typeof request.password !== 'string') return reply('invalid');
    const buttons = Array.from(form.querySelectorAll('button,input[type="submit"]')).filter(visible);
    const namedButtons = buttons.filter(e => /^(登录|登錄|login|sign in)$/i.test((e.textContent || e.value || '').replace(/\s/g,'')));
    const submits = buttons.filter(e => e.type === 'submit');
    const button = namedButtons.length === 1 ? namedButtons[0] : submits.length === 1 ? submits[0] : null;
    if (!button) return reply('unsupported');
    const target = new URL(button.getAttribute('formaction') || form.getAttribute('action') || location.href, location.href);
    if (target.origin !== location.origin || target.pathname !== location.pathname || target.username || target.password ||
        (button.getAttribute('formtarget') || form.getAttribute('target') || '_self') !== '_self') return reply('unsupported');
    const fill = (input,value) => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(input,value);
        input.dispatchEvent(new Event('input',{bubbles:true}));
        input.dispatchEvent(new Event('change',{bubbles:true}));
    };
    fill(account,request.account); fill(password,request.password);
    if (codes.length) { codes[0].scrollIntoView({block:'center'}); return reply('captcha'); }
    // School scripts own encryption, risk checks and the actual submission. Never repeat here.
    button.click();
    return reply('submitted');
})
