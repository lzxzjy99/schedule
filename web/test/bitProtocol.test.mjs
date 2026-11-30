import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { BitSsoCrypto, BitWebVpnUrl } from '../lib/bitCrypto.js';
import { BitEndpoints, BitHttpResponse } from '../lib/bitHttp.js';
import { BitTeachingCenterClient } from '../lib/bitClient.js';
import { BitJsonCourseParser } from '../public/js/domain/bitParsers.js';
import { BitAcademicCalendar } from '../public/js/domain/bitCalendar.js';
import { defaultSettings } from '../public/js/domain/eventRules.js';

test('WebVPN host encoding matches BIT official teaching center routes (BitSsoCryptoTest parity)', () => {
  assert.equal(
    BitWebVpnUrl.encodeHost('jxzxehall.bit.edu.cn'),
    '77726476706e69737468656265737421faef5b842238695c72468ba58c1b26316e8e7f6f'
  );
  assert.equal(
    BitWebVpnUrl.encodeHost('jxzxehallapp.bit.edu.cn'),
    '77726476706e69737468656265737421faef5b842238695c720999bcd6572a216b231105adc27d'
  );
  assert.equal(
    BitWebVpnUrl.toWebVpn(BitEndpoints.TIMETABLE_LANDING),
    'https://webvpn.bit.edu.cn/https/77726476706e69737468656265737421faef5b842238695c720999bcd6572a216b231105adc27d/jwapp/sys/wdkbby/*default/index.do'
  );
});

test('AES, CSRF headers, and RSA+AES gateway round-trip match Android implementation', () => {
  const rawKey = Buffer.from(Array.from({ length: 16 }, (_, i) => i + 1));
  const encodedKey = rawKey.toString('base64');
  const encrypted = BitSsoCrypto.encryptAesBase64('pass word 123!', encodedKey);
  const decipher = crypto.createDecipheriv('aes-128-ecb', rawKey, null);
  const decrypted = Buffer.concat([decipher.update(Buffer.from(encrypted, 'base64')), decipher.final()]).toString('utf8');
  assert.equal(decrypted, 'pass word 123!');

  assert.throws(() => BitSsoCrypto.encryptAesBase64('abc', Buffer.from([1, 2, 3, 4, 5]).toString('base64')));

  const csrf = BitSsoCrypto.protectedCsrfHeaders();
  assert.match(csrf['Csrf-Key'], /^[A-Za-z0-9]{32}$/);
  assert.match(csrf['Csrf-Value'], /^[0-9a-f]{32}$/);
  assert.equal(csrf['Sid-Language'], 'zh_CN');

  const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
  const pem = publicKey.export({ type: 'spki', format: 'pem' });
  const enc = BitSsoCrypto.encryptGatewayBody({ userId: 'u-123' }, pem);
  const recoveredB64 = crypto.privateDecrypt(
    { key: privateKey, padding: crypto.constants.RSA_PKCS1_PADDING },
    Buffer.from(enc.encryptedKey, 'base64')
  ).toString('utf8');
  const recoveredAes = Buffer.from(recoveredB64, 'base64');
  assert.deepEqual(recoveredAes, enc.aesKey);

  const respCipher = crypto.createCipheriv('aes-128-ecb', recoveredAes, null);
  const inner = JSON.stringify({ data: { tel: 'opaque-1', maskTel: '138****0000' } });
  const encryptedResp = JSON.stringify(
    Buffer.concat([respCipher.update(Buffer.from(inner, 'utf8')), respCipher.final()]).toString('base64')
  );
  const decoded = BitSsoCrypto.decryptGatewayResponse(encryptedResp, enc.aesKey);
  assert.equal(decoded.data.tel, 'opaque-1');
  assert.equal(decoded.data.maskTel, '138****0000');
});

test('endpoint allowlist permits only official BIT HTTPS origins', () => {
  assert.equal(BitEndpoints.allowed('https://sso.bit.edu.cn/cas/login'), true);
  assert.equal(BitEndpoints.allowed('https://webvpn.bit.edu.cn/login?cas_login=true'), true);
  assert.equal(BitEndpoints.allowed('https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/modules/xskcb/cxxszhxqkb.do'), true);
  assert.equal(BitEndpoints.allowed('http://sso.bit.edu.cn/cas/login'), false);
  assert.equal(BitEndpoints.allowed('https://evil.example.com/cas/login'), false);
  assert.equal(BitEndpoints.allowed('https://user:pass@sso.bit.edu.cn/cas/login'), false);
  assert.equal(BitEndpoints.allowed('https://sso.bit.edu.cn:8443/cas/login'), false);
});

class FakeBitTransport {
  constructor({ campus = true, handler }) {
    this.campus = campus;
    this.handler = handler;
    this.cookies = new Map();
    this.loginPostCount = 0;
    this.hasCasTgc = false;
  }

  async get(url) {
    return this.handler('GET', url instanceof URL ? url : new URL(url), null, null);
  }

  async postForm(url, fields) {
    const u = url instanceof URL ? url : new URL(url);
    if (u.pathname === '/cas/login') this.loginPostCount++;
    return this.handler('POST', u, fields, null);
  }

  async postRaw(url, body) {
    return this.handler('POST', url instanceof URL ? url : new URL(url), null, body);
  }

  cookieValue(name, host = null) {
    return this.cookies.get(`${host || ''}:${name}`) || null;
  }

  setCookie(name, value, domain) {
    this.cookies.set(`${domain}:${name}`, value);
  }

  hasValidCookie(domain, names) {
    return names.some((n) => Boolean(this.cookies.get(`${domain}:${n}`)));
  }

  clearCookies() {
    this.cookies.clear();
    this.hasCasTgc = false;
  }

  async isCampusNetwork() {
    return this.campus;
  }
}

const aesKey = Buffer.from(Array.from({ length: 16 }, (_, i) => i + 7)).toString('base64');
const loginHtml = `
  <html><body>
    <form id="normalLoginForm" action="login" method="post">
      <p id="login-page-flowkey">e1s1-flow</p>
      <p id="login-croypto">${aesKey}</p>
      <p id="riskSystemSwitch">USTC</p>
      <p id="targetSystem">sso</p>
      <p id="siteId">sourceId</p>
    </form>
  </body></html>
`;
const calendarJson = JSON.stringify({ data: [{ XQ: 7, RQ: '2026-09-13' }, { XQ: 1, RQ: '2026-09-07' }] });
const scheduleJson = JSON.stringify({
  code: '0',
  datas: {
    cxxszhxqkb: {
      rows: [
        { XNXQDM: '2026-2027-1', KCH: 'CS101', KCM: '程序设计', KXH: '01', SKJS: '王老师', JASMC: '良乡校区理学楼B101', SKZC: '11111111', SKXQ: 2, KSJC: 1, JSJC: 2 },
      ],
    },
  },
});

const okResp = (url, body, type = 'text/html') => new BitHttpResponse(200, url, type, null, Buffer.from(body));
const redirResp = (url, loc) => new BitHttpResponse(302, url, 'text/html', loc, Buffer.alloc(0));

test('campus login authenticates, calibrates week-1 Monday, fetches schedule, and reuses session', async () => {
  const transport = new FakeBitTransport({
    campus: true,
    handler: (method, uri, form) => {
      if (uri.hostname === 'jxzxehall.bit.edu.cn' && uri.pathname === '/auth-protocol-core/login') {
        return redirResp(uri, 'https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback');
      }
      if (method === 'GET' && uri.hostname === 'sso.bit.edu.cn' && uri.pathname === '/cas/login') {
        return okResp(uri, loginHtml);
      }
      if (uri.pathname.startsWith('/cas/api/protected/user/findCaptchaCount/')) {
        return okResp(uri, JSON.stringify({ code: 200, data: { captchaInvisible: false } }), 'application/json');
      }
      if (uri.pathname === '/ustc-rba-front/fp') {
        return okResp(uri, JSON.stringify({ responsetoken: 'risk-tok-1' }), 'application/json');
      }
      if (method === 'POST' && uri.hostname === 'sso.bit.edu.cn' && uri.pathname === '/cas/login') {
        assert.equal(form.username, 'student1');
        assert.equal(form.riskEngine, 'true');
        assert.notEqual(form.password, 'secret');
        return redirResp(uri, 'https://jxzxehall.bit.edu.cn/auth-protocol-core/callback?ticket=ST-123');
      }
      if (uri.hostname === 'jxzxehall.bit.edu.cn' && uri.pathname === '/auth-protocol-core/callback') {
        return okResp(uri, 'ok');
      }
      if (uri.hostname === 'jxzxehallapp.bit.edu.cn' && uri.pathname.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY)) {
        const q = JSON.parse(form.requestParamStr);
        assert.equal(q.XNXQDM, '2026-2027-1');
        assert.equal(q.ZC, '1');
        return okResp(uri, calendarJson, 'application/json');
      }
      if (uri.hostname === 'jxzxehallapp.bit.edu.cn' && uri.pathname.endsWith('cxxszhxqkb.do')) {
        return okResp(uri, scheduleJson, 'application/json');
      }
      if (uri.hostname === 'jxzxehallapp.bit.edu.cn') {
        return okResp(uri, '<html>wdkbby</html>');
      }
      throw new Error(`Unexpected: ${method} ${uri}`);
    },
  });

  const client = new BitTeachingCenterClient(transport);
  const res = await client.loginAndFetch('student1', 'secret', defaultSettings(), 'AUTO', false);
  assert.equal(res.status, 'SUCCESS');
  assert.equal(res.usedWebVpn, false);
  assert.equal(res.plan.semester.weekOneMonday, '2026-09-07');
  assert.equal(res.plan.courses[0].name, '程序设计');

  const postsBefore = transport.loginPostCount;
  const reused = await client.tryFetchWithSession(defaultSettings());
  assert.equal(reused.status, 'SUCCESS');
  assert.equal(transport.loginPostCount, postsBefore);
});

test('captcha challenge pauses login and resumes after user code', async () => {
  const samplePng = Buffer.from([0x89, 0x50, 0x4e, 0x47, 1, 2, 3, 4]).toString('base64');
  let capturedCode = null;
  const transport = new FakeBitTransport({
    campus: true,
    handler: (method, uri, form) => {
      if (uri.hostname === 'jxzxehall.bit.edu.cn' && uri.pathname === '/auth-protocol-core/login') {
        return redirResp(uri, 'https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback');
      }
      if (method === 'GET' && uri.hostname === 'sso.bit.edu.cn' && uri.pathname === '/cas/login') return okResp(uri, loginHtml);
      if (uri.pathname.startsWith('/cas/api/protected/user/findCaptchaCount/')) {
        return okResp(
          uri,
          JSON.stringify({
            code: 200,
            data: { captchaInvisible: true, captchaUrl: `data:image/png;base64,${samplePng}`, captchaPayload: { id: 'c1' } },
          }),
          'application/json'
        );
      }
      if (uri.pathname === '/ustc-rba-front/fp') return new BitHttpResponse(500, uri, 'text/plain', null, Buffer.from('down'));
      if (method === 'POST' && uri.hostname === 'sso.bit.edu.cn' && uri.pathname === '/cas/login') {
        capturedCode = form.captcha_code;
        return redirResp(uri, 'https://jxzxehall.bit.edu.cn/auth-protocol-core/callback?ticket=ST-cap');
      }
      if (uri.hostname === 'jxzxehall.bit.edu.cn' && uri.pathname === '/auth-protocol-core/callback') return okResp(uri, 'ok');
      if (uri.hostname === 'jxzxehallapp.bit.edu.cn' && uri.pathname.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY)) return okResp(uri, calendarJson, 'application/json');
      if (uri.hostname === 'jxzxehallapp.bit.edu.cn' && uri.pathname.endsWith('cxxszhxqkb.do')) return okResp(uri, scheduleJson, 'application/json');
      if (uri.hostname === 'jxzxehallapp.bit.edu.cn') return okResp(uri, 'ok');
      throw new Error(`Unexpected: ${method} ${uri}`);
    },
  });

  const client = new BitTeachingCenterClient(transport);
  const paused = await client.loginAndFetch('student1', 'secret', defaultSettings(), 'CAMPUS', true);
  assert.equal(paused.status, 'CAPTCHA');
  assert.ok(paused.pending.challenge.imageDataUrl.startsWith('data:image/png;base64,'));

  const done = await client.continueWithCaptcha(paused.pending, 'ABCD');
  assert.equal(done.status, 'SUCCESS');
  assert.equal(capturedCode, 'ABCD');
});

test('auto route falls back to WebVPN when campus host is unreachable', async () => {
  let sawWebVpn = false;
  const transport = new FakeBitTransport({
    campus: true,
    handler: (method, uri) => {
      if (uri.hostname === 'jxzxehall.bit.edu.cn') throw new Error('campus unreachable');
      if (uri.hostname === 'webvpn.bit.edu.cn' && uri.pathname === '/set-fingerprint') return redirResp(uri, '/login');
      if (method === 'GET' && uri.hostname === 'sso.bit.edu.cn' && uri.pathname === '/cas/login') {
        if (transport.hasCasTgc) {
          const svc = uri.searchParams.get('service');
          return redirResp(uri, `${svc}?ticket=ST-reused`);
        }
        return okResp(uri, loginHtml);
      }
      if (uri.pathname.startsWith('/cas/api/protected/user/findCaptchaCount/')) {
        return okResp(uri, JSON.stringify({ code: 200, data: { captchaInvisible: false } }), 'application/json');
      }
      if (uri.pathname === '/ustc-rba-front/fp') return okResp(uri, JSON.stringify({ responsetoken: 'tok' }), 'application/json');
      if (method === 'POST' && uri.hostname === 'sso.bit.edu.cn' && uri.pathname === '/cas/login') {
        transport.hasCasTgc = true;
        return redirResp(uri, 'https://webvpn.bit.edu.cn/login?cas_login=true&ticket=ST-vpn');
      }
      if (uri.hostname === 'webvpn.bit.edu.cn' && uri.pathname === '/login') {
        sawWebVpn = true;
        transport.setCookie('wengine_vpn_ticketwebvpn_bit_edu_cn', 'vpn-session', 'webvpn.bit.edu.cn');
        return okResp(uri, 'ok');
      }
      if (uri.hostname === 'webvpn.bit.edu.cn' && uri.pathname.endsWith('/auth-protocol-core/login')) {
        return redirResp(uri, 'https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback');
      }
      if (uri.hostname === 'webvpn.bit.edu.cn' && uri.pathname.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY)) return okResp(uri, calendarJson, 'application/json');
      if (uri.hostname === 'webvpn.bit.edu.cn' && uri.pathname.endsWith('cxxszhxqkb.do')) return okResp(uri, scheduleJson, 'application/json');
      if (uri.hostname === 'webvpn.bit.edu.cn') return okResp(uri, 'ok');
      throw new Error(`Unexpected: ${method} ${uri}`);
    },
  });

  const client = new BitTeachingCenterClient(transport);
  const res = await client.loginAndFetch('student1', 'secret', defaultSettings(), 'AUTO', false);
  assert.equal(res.status, 'SUCCESS');
  assert.equal(sawWebVpn, true);
  assert.equal(res.usedWebVpn, true);
});

test('BitJsonCourseParser rejects out-of-range period rows', () => {
  const bad = JSON.stringify({
    code: '0',
    datas: { cxxszhxqkb: { rows: [{ XNXQDM: '2026-2027-1', KCH: 'BAD01', KCM: '坏数据', SKZC: '1', SKXQ: 1, KSJC: 1, JSJC: 99 }] } },
  });
  assert.throws(() => BitJsonCourseParser.parse(bad, BitAcademicCalendar.defaultSemester(), '2026-2027-1'));
});
