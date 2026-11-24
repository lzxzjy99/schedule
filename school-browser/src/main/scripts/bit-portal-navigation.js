(function (request) {
    'use strict';
    function reply(status, url) { return JSON.stringify(url ? { status: status, url: url } : { status: status }); }
    function approved(raw) {
        if (typeof raw !== 'string' || !raw || raw.length > 8000 || /[\\\s]/.test(raw)) return null;
        try {
            var url = new URL(raw, location.href);
            if (url.protocol !== 'https:' || url.username || url.password || url.port ||
                ['sso.bit.edu.cn', 'jxzxehall.bit.edu.cn', 'jxzxehallapp.bit.edu.cn'].indexOf(url.hostname) < 0 ||
                url.pathname.indexOf('%') >= 0) return null;
            return url;
        } catch (_) { return null; }
    }
    function title(element) {
        return (element.getAttribute('amp-title') || '').replace(/\s/g, '').replace(/（/g, '(').replace(/）/g, ')');
    }
    function visible(element) {
        if (!element || !element.isConnected || !element.getClientRects().length) return false;
        for (var node = element; node; node = node.parentElement) {
            var style = getComputedStyle(node);
            if (node.hidden || node.classList.contains('amp-hide') || style.display === 'none' ||
                style.visibility === 'hidden' || style.visibility === 'collapse') return false;
        }
        return true;
    }
    function click(element) {
        element.scrollIntoView({ block: 'center', inline: 'center' });
        element.click();
    }
    function openApp(element) {
        if (element.getAttribute('amp-haspermission') === 'false' ||
            element.getAttribute('amp-opening') === 'false' || element.getAttribute('amp-maintaining') === 'true' ||
            element.getAttribute('amp-show-nopermission') === 'true') return reply('unavailable');
        // Only intercept the official, synchronous app-open handler, then restore window.open.
        // No native bridge, persistent URL, private API, permission bypass or global popup permission.
        var original = window.open, opened = [], invalid = false;
        window.open = function (raw) {
            var url = approved(raw);
            if (url) opened.push(url.href); else invalid = true;
            return null;
        };
        try { click(element); }
        finally { window.open = original; }
        if (invalid) return reply('blocked');
        if (opened.length > 1) return reply('ambiguous');
        return opened.length ? reply('navigate', opened[0]) : reply('clicked');
    }
    var here = approved(location.href);
    if (!here || here.hostname !== 'jxzxehall.bit.edu.cn' ||
        ['/new/index.html', '/new/indexShell.html', '/new/thirdAppIndexShell.html'].indexOf(here.pathname) < 0) {
        return reply('wrong_page');
    }
    if (here.pathname !== '/new/index.html') {
        var frame = document.getElementById('reportFrame');
        var destination = frame && approved(frame.getAttribute('src'));
        if (!destination) return reply('wait');
        if (destination.hostname !== 'jxzxehallapp.bit.edu.cn' ||
            destination.pathname !== '/jwapp/sys/wdkbby/*default/index.do') return reply('wait');
        return reply('navigate', destination.href);
    }
    if (request.appClicked) {
        var enter = document.getElementById('ampDetailEnter');
        return visible(enter) && title(enter) === '我的课表(本研)' ? openApp(enter) : reply('wait');
    }
    var cards = Array.from(document.querySelectorAll('.appFlag[amp-title]'));
    if (cards.length > 2000) return reply('ambiguous');
    var matches = cards.filter(function (card) { return visible(card) && title(card) === '我的课表(本研)'; });
    // The portal may render the same app in both recent-use and search results.
    var identities = new Set(matches.map(function (card) {
        return (card.getAttribute('amp-appid') || '') + '|' + (card.getAttribute('amp-url') || '');
    }));
    if (identities.size > 1) return reply('ambiguous');
    if (matches.length) return openApp(matches[0]);
    if (!request.searchOpened) {
        var header = document.getElementById('ampPageHeaderSearch');
        if (!visible(header)) return reply('wait');
        click(header);
        return reply('search_opened');
    }
    if (request.search && !request.searched) {
        var input = document.getElementById('ampServiceSearchInput');
        var button = document.getElementById('ampServiceSousuo');
        if (!visible(input) || !visible(button) || input.tagName !== 'INPUT') return reply('wait');
        var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
        setter.call(input, '我的课表');
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        click(button);
        input.blur();
        return reply('searched');
    }
    return reply('wait');
})
