const assert = require('node:assert/strict');
const test = require('node:test');
const fs = require('node:fs');
const path = require('node:path');
const { JSDOM } = require('jsdom');
const source = fs.readFileSync(path.join(__dirname, '../school-browser/src/main/scripts/bit-portal-navigation.js'), 'utf8');
const portal = 'https://jxzxehall.bit.edu.cn/new/index.html?browser=no';
const timetable = 'https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/*default/index.do#/xskcb';
const card = (extra = '', title = '我的课表（本研）', id = 'timetable') =>
  `<div class="appFlag" amp-title="${title}" amp-appid="${id}" amp-url="${timetable}" ${extra}></div>`;

function fixture(html, url = portal) {
  const dom = new JSDOM(html, { url, runScripts: 'outside-only' });
  const win = dom.window;
  const scrolled = [];
  win.HTMLElement.prototype.getClientRects = function () { return [{ width: 100, height: 20 }]; };
  win.HTMLElement.prototype.scrollIntoView = function () { scrolled.push(this); };
  return { win, scrolled, run: request => JSON.parse(win.eval(`(${source})(${JSON.stringify(request || {})})`)),
    close: () => win.close() };
}

test('opens the real search control after scrolling it into view and waits for delayed recent cards', () => {
  const f = fixture('<div id="ampPageHeaderSearch"></div><aside id="recent"></aside>');
  try {
    let clicks = 0;
    f.win.document.querySelector('#ampPageHeaderSearch').onclick = () => clicks++;
    assert.equal(f.run().status, 'search_opened');
    assert.equal(clicks, 1);
    assert.equal(f.scrolled[0].id, 'ampPageHeaderSearch');
    assert.equal(f.run({ searchOpened: true }).status, 'wait');
    f.win.document.querySelector('#recent').innerHTML = card();
    f.win.document.querySelector('.appFlag').onclick = () => f.win.open(timetable);
    assert.deepEqual(f.run({ searchOpened: true }), { status: 'navigate', url: timetable });
  } finally { f.close(); }
});

test('search fallback only sets the known search field and dispatches normal events once', () => {
  const f = fixture('<input id="ampServiceSearchInput"><span id="ampServiceSousuo"></span>' +
    '<input type="password" value="fixture-private"><input name="other" value="unchanged">');
  try {
    const input = f.win.document.querySelector('#ampServiceSearchInput');
    const events = [];
    input.addEventListener('input', () => events.push('input'));
    input.addEventListener('change', () => events.push('change'));
    f.win.document.querySelector('#ampServiceSousuo').onclick = () => {
      events.push('search');
      assert.equal(input.value, '我的课表');
    };
    assert.equal(f.run({ searchOpened: true, search: true }).status, 'searched');
    assert.deepEqual(events, ['input', 'change', 'search']);
    assert.equal(f.run({ searchOpened: true, search: true, searched: true }).status, 'wait');
    assert.equal(events.length, 3);
    assert.equal(f.win.document.querySelector('[type=password]').value, 'fixture-private');
    assert.equal(f.win.document.querySelector('[name=other]').value, 'unchanged');
  } finally { f.close(); }
});

test('normalizes parentheses and spacing but ignores similarly named services and hidden cards', () => {
  const f = fixture(card('', '我的课表（研究生）') + '<section class="amp-hide">' + card() + '</section>' +
    card('', ' 我 的课表 ( 本研 ) '));
  try {
    for (const element of f.win.document.querySelectorAll('.appFlag')) {
      element.onclick = () => f.win.open(timetable);
    }
    assert.deepEqual(f.run(), { status: 'navigate', url: timetable });
    assert.equal(f.scrolled.length, 1);
    assert.match(f.scrolled[0].getAttribute('amp-title'), /我 的课表/);
  } finally { f.close(); }
});

test('repeated copies of one service open once; conflicting identities stop without clicking', () => {
  for (const conflicting of [false, true]) {
    const f = fixture(card() + card('', '我的课表(本研)', conflicting ? 'different' : 'timetable'));
    try {
      let clicks = 0;
      for (const element of f.win.document.querySelectorAll('.appFlag')) {
        element.onclick = () => { clicks++; f.win.open(timetable); };
      }
      assert.equal(f.run().status, conflicting ? 'ambiguous' : 'navigate');
      assert.equal(clicks, conflicting ? 0 : 1);
    } finally { f.close(); }
  }
});

test('captures the official window.open in memory and restores its original function', () => {
  const f = fixture(card());
  try {
    const original = f.win.open;
    f.win.document.querySelector('.appFlag').onclick = () => f.win.open('/new/indexShell.html');
    assert.deepEqual(f.run(), { status: 'navigate', url: 'https://jxzxehall.bit.edu.cn/new/indexShell.html' });
    assert.equal(f.win.open, original);
    assert.equal(f.win.location.href, portal);
    assert.equal(f.win.localStorage.length, 0);
  } finally { f.close(); }
});

test('uses official app-detail entry only for the exact target after its card was clicked', () => {
  const f = fixture('<button id="ampDetailEnter" amp-title="我的课表（本研）"></button>');
  try {
    let clicks = 0;
    f.win.document.querySelector('button').onclick = () => { clicks++; f.win.open(timetable); };
    assert.equal(f.run({ searchOpened: true }).status, 'wait');
    assert.deepEqual(f.run({ appClicked: true }), { status: 'navigate', url: timetable });
    f.win.document.querySelector('button').setAttribute('amp-title', '其他应用');
    assert.equal(f.run({ appClicked: true }).status, 'wait');
    assert.equal(clicks, 1);
  } finally { f.close(); }
});

test('permission, opening and maintenance flags prevent opening the target', () => {
  for (const attributes of ['amp-haspermission="false"', 'amp-opening="false"', 'amp-maintaining="true"']) {
    const f = fixture(card(attributes));
    try {
      assert.equal(f.run().status, 'unavailable');
      assert.equal(f.scrolled.length, 0);
    } finally { f.close(); }
  }
});

test('rejects external hosts, credentials, insecure schemes and nonstandard ports from official popup handlers', () => {
  for (const url of ['https://evil.example/', 'https://jxzxehallapp.bit.edu.cn.evil.example/',
    'http://jxzxehallapp.bit.edu.cn/', 'javascript:alert(1)', 'https://user:secret@sso.bit.edu.cn/',
    'https://sso.bit.edu.cn:8443/', 'https://sso.bit.edu.cn/%2Fcas/login']) {
    const f = fixture(card());
    try {
      const original = f.win.open;
      f.win.document.querySelector('.appFlag').onclick = () => f.win.open(url);
      assert.equal(f.run().status, 'blocked', url);
      assert.equal(f.win.open, original);
    } finally { f.close(); }
  }
});

test('multiple popup targets are treated as ambiguous instead of navigating', () => {
  const f = fixture(card());
  try {
    f.win.document.querySelector('.appFlag').onclick = () => { f.win.open(timetable); f.win.open(portal); };
    assert.equal(f.run().status, 'ambiguous');
  } finally { f.close(); }
});

test('shell follows only the official reportFrame pointing to the known timetable path', () => {
  const f = fixture(`<iframe id="reportFrame" src="${timetable}"></iframe>`,
    'https://jxzxehall.bit.edu.cn/new/indexShell.html');
  try {
    assert.deepEqual(f.run(), { status: 'navigate', url: timetable });
    for (const src of ['https://evil.example/', 'https://jxzxehallapp.bit.edu.cn/other', '']) {
      f.win.document.querySelector('iframe').setAttribute('src', src);
      assert.equal(f.run().status, 'wait');
    }
  } finally { f.close(); }
});

test('never runs portal actions on the login page, another route or an untrusted origin', () => {
  for (const url of ['https://sso.bit.edu.cn/cas/login', 'https://jxzxehall.bit.edu.cn/other',
    'https://jxzxehall.bit.edu.cn.evil.example/new/index.html', timetable]) {
    const f = fixture(card() + '<input value="private">', url);
    try {
      assert.equal(f.run().status, 'wrong_page');
      assert.equal(f.scrolled.length, 0);
    } finally { f.close(); }
  }
});

test('waits for missing DOM controls and does not click search repeatedly', () => {
  const f = fixture('<div id="ampPageHeaderSearch" style="display:none"></div>');
  try {
    assert.equal(f.run().status, 'wait');
    assert.equal(f.run({ searchOpened: true, search: true }).status, 'wait');
    assert.equal(f.scrolled.length, 0);
  } finally { f.close(); }
});
