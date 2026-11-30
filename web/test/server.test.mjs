import test from 'node:test';
import assert from 'node:assert/strict';
import { createAppServer } from '../server.mjs';
import { createApiHandler, unsealSessionPayload } from '../lib/apiHandler.js';
import { BitTeachingCenterClient } from '../lib/bitClient.js';
import { BitHttpClient } from '../lib/bitHttp.js';
import { defaultSettings } from '../public/js/domain/eventRules.js';

function startTestServer(opts) {
  return new Promise((resolve) => {
    const server = createAppServer(opts);
    server.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      resolve({ server, baseUrl: `http://127.0.0.1:${addr.port}` });
    });
  });
}

test('server serves PWA static files, health endpoint, BIT multi-step sync, and AI proxy', async () => {
  const fakePlan = {
    courses: [{ id: 'c1', code: 'MTH10013', name: '数学分析I', classNumber: '01' }],
    meetings: [{ id: 'm1', courseId: 'c1', teacher: '张老师', weekday: 1, firstPeriod: 3, lastPeriod: 4, weeks: [1, 2], location: '良乡校区文萃楼F202' }],
    unresolved: [],
    conflicts: [],
    snapshot: { rows: [['周一', '周二', '周三', '周四', '周五'], ['数学分析I', '', '', '', '']] },
    semester: { id: 'bit-2026-fall', name: '2026—2027 学年第一学期', academicYear: 2026, term: 1, weekOneMonday: '2026-09-21' },
  };

  const fakeClient = {
    clearSession() {},
    async tryFetchWithSession() { return null; },
    async loginAndFetch(account) {
      return {
        status: 'CAPTCHA',
        pending: { username: account, challenge: { imageDataUrl: 'data:image/png;base64,AAAA' } },
      };
    },
    async refreshCaptcha(pending) {
      return { ...pending, challenge: { imageDataUrl: 'data:image/png;base64,BBBB' } };
    },
    async continueWithCaptcha(pending, code) {
      if (code === 'BAD') return { status: 'FAILED', reason: 'CAPTCHA_INVALID', message: '验证码错误' };
      return {
        status: 'SMS',
        pending: { ...pending, challenge: { maskedPhone: '138****0000' } },
      };
    },
    async continueWithSms(_pending, code) {
      assert.equal(code, '654321');
      return { status: 'SUCCESS', plan: fakePlan, semesterLabels: ['2026-2027-1'], usedWebVpn: true };
    },
  };

  const { server, baseUrl } = await startTestServer({
    clientFactory: () => fakeClient,
    aiExtractor: async (apiKey, input) => {
      assert.equal(apiKey, 'sk-test');
      return [{ title: '组会', location: '图书馆', start: `${input.date}T15:00`, duration: 60, evidence: input.text, kind: 'EVENT', deadline: null }];
    },
  });

  try {
    const health = await fetch(`${baseUrl}/api/health`).then((r) => r.json());
    assert.deepEqual(health, { ok: true, school: 'bit', version: '1.8.1' });

    const html = await fetch(`${baseUrl}/`).then((r) => r.text());
    assert.ok(html.includes('轻课 · 北理工'));

    const wav = await fetch(`${baseUrl}/assets/reminder_chime.wav`);
    assert.equal(wav.status, 200);

    const loginRes = await fetch(`${baseUrl}/api/bit/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ account: '1120230001', password: 'pw', route: 'AUTO', settings: defaultSettings() }),
    }).then((r) => r.json());
    assert.equal(loginRes.status, 'CAPTCHA');
    assert.equal(loginRes.imageDataUrl, 'data:image/png;base64,AAAA');

    const refreshed = await fetch(`${baseUrl}/api/bit/captcha/refresh`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sessionId: loginRes.sessionId }),
    }).then((r) => r.json());
    assert.equal(refreshed.imageDataUrl, 'data:image/png;base64,BBBB');

    const badCap = await fetch(`${baseUrl}/api/bit/captcha/submit`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sessionId: loginRes.sessionId, code: 'BAD' }),
    }).then((r) => r.json());
    assert.equal(badCap.status, 'FAILED');

    const smsChallenge = await fetch(`${baseUrl}/api/bit/captcha/submit`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sessionId: loginRes.sessionId, code: 'GOOD' }),
    }).then((r) => r.json());
    assert.equal(smsChallenge.status, 'SMS');
    assert.equal(smsChallenge.maskedPhone, '138****0000');

    const success = await fetch(`${baseUrl}/api/bit/sms/submit`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sessionId: loginRes.sessionId, code: '654321', trustDevice: true }),
    }).then((r) => r.json());
    assert.equal(success.status, 'SUCCESS');
    assert.equal(success.plan.courses[0].name, '数学分析I');

    const aiRes = await fetch(`${baseUrl}/api/ai/extract`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ apiKey: 'sk-test', text: '今天下午3点图书馆组会', date: '2026-11-30' }),
    }).then((r) => r.json());
    assert.equal(aiRes.ok, true);
    assert.equal(aiRes.suggestions[0].title, '组会');

    const missingApi = await fetch(`${baseUrl}/api/unknown`);
    assert.equal(missingApi.status, 404);
  } finally {
    server.closeAllSessions();
    server.close();
  }
});

test('stateless Cloudflare Pages mode seals session across fresh isolates without storing image payload', async () => {
  const secret = 'test-cloudflare-pages-session-secret-0123456789';
  const fakePlan = {
    courses: [{ id: 'c1', code: 'MTH10013', name: '高等代数', classNumber: '01' }],
    meetings: [{ id: 'm1', courseId: 'c1', teacher: '李老师', weekday: 2, firstPeriod: 1, lastPeriod: 2, weeks: [1], location: '中关村信息教学楼2001' }],
    unresolved: [],
    conflicts: [],
    snapshot: { rows: [['高等代数']] },
    semester: { id: 'bit-2026-fall', name: '2026—2027 学年第一学期', academicYear: 2026, term: 1, weekOneMonday: '2026-09-21' },
  };

  function makeIsolateHandler() {
    const http = new BitHttpClient(async () => false);
    const client = {
      activeWebVpn: null,
      clearSession() {
        this.activeWebVpn = null;
        http.clearCookies();
      },
      exportSessionState() {
        return { activeWebVpn: this.activeWebVpn, cookies: http.exportCookies() };
      },
      importSessionState(state) {
        this.activeWebVpn = state?.activeWebVpn ?? null;
        http.importCookies(state?.cookies || []);
      },
      async tryFetchWithSession() {
        if (this.activeWebVpn === true && http.cookieValue('wengine_vpn_ticket', 'webvpn.bit.edu.cn') === 'vpn-ok') {
          return { status: 'SUCCESS', plan: fakePlan, semesterLabels: ['2026-2027-1'], usedWebVpn: true };
        }
        return null;
      },
      async loginAndFetch(username, password) {
        http.setCookie('JSESSIONID', 'cas-1', 'sso.bit.edu.cn');
        return {
          status: 'CAPTCHA',
          pending: {
            phase: 'WEBVPN',
            webVpn: true,
            username,
            password,
            settings: defaultSettings(),
            challenge: {
              username,
              password,
              serviceUrl: 'https://webvpn.bit.edu.cn/login?cas_login=true',
              referer: 'https://sso.bit.edu.cn/cas/login',
              page: { execution: 'e1s1', cryptoKey: 'k1', formAction: new URL('https://sso.bit.edu.cn/cas/login') },
              imageDataUrl: 'data:image/png;base64,HUGE_IMAGE_DATA',
              captchaPayloadJson: '{}',
            },
          },
        };
      },
      async refreshCaptcha(pending) {
        assert.equal(http.cookieValue('JSESSIONID', 'sso.bit.edu.cn'), 'cas-1');
        assert.ok(pending.challenge.page.formAction instanceof URL);
        return {
          ...pending,
          challenge: { ...pending.challenge, imageDataUrl: 'data:image/png;base64,REFRESHED_PNG' },
        };
      },
      async continueWithCaptcha(pending, code) {
        assert.equal(http.cookieValue('JSESSIONID', 'sso.bit.edu.cn'), 'cas-1');
        if (code !== 'OK') return { status: 'FAILED', reason: 'CAPTCHA_INVALID', message: '验证码错误' };
        this.activeWebVpn = true;
        http.setCookie('wengine_vpn_ticket', 'vpn-ok', 'webvpn.bit.edu.cn');
        return { status: 'SUCCESS', plan: fakePlan, semesterLabels: ['2026-2027-1'], usedWebVpn: true };
      },
    };
    return createApiHandler({ clientFactory: () => client, stateless: true, sessionSecret: secret });
  }

  const callIsolate = async (path, body) => {
    const req = new Request(`https://qingke-bit.pages.dev${path}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    const resp = await makeIsolateHandler().handleWebRequest(req);
    return { status: resp.status, json: await resp.json() };
  };

  const step1 = await callIsolate('/api/bit/login', {
    account: '1120230001',
    password: 'pw',
    route: 'WEBVPN',
    settings: defaultSettings(),
  });
  assert.equal(step1.status, 200);
  assert.equal(step1.json.status, 'CAPTCHA');
  assert.ok(step1.json.sessionId.startsWith('v1.'));
  const unsealed1 = await unsealSessionPayload(secret, step1.json.sessionId);
  assert.equal(unsealed1.pending.data.challenge.imageDataUrl, undefined);
  assert.equal(unsealed1.clientState.cookies[0].value, 'cas-1');

  const step2 = await callIsolate('/api/bit/captcha/refresh', { sessionId: step1.json.sessionId });
  assert.equal(step2.status, 200);
  assert.equal(step2.json.imageDataUrl, 'data:image/png;base64,REFRESHED_PNG');

  const badStep = await callIsolate('/api/bit/captcha/submit', { sessionId: step2.json.sessionId, code: 'BAD' });
  assert.equal(badStep.status, 200);
  assert.equal(badStep.json.status, 'FAILED');

  const step3 = await callIsolate('/api/bit/captcha/submit', { sessionId: badStep.json.sessionId, code: 'OK' });
  assert.equal(step3.status, 200);
  assert.equal(step3.json.status, 'SUCCESS');
  const unsealedSuccess = await unsealSessionPayload(secret, step3.json.sessionId);
  assert.equal(unsealedSuccess.pending, null);
  assert.equal(unsealedSuccess.clientState.activeWebVpn, true);

  const reused = await callIsolate('/api/bit/login', {
    sessionId: step3.json.sessionId,
    reuseSession: true,
    account: '1120230001',
    password: 'pw',
    route: 'WEBVPN',
    settings: defaultSettings(),
  });
  assert.equal(reused.status, 200);
  assert.equal(reused.json.status, 'SUCCESS');

  const tampered = await callIsolate('/api/bit/captcha/submit', { sessionId: `${step1.json.sessionId}x`, code: 'OK' });
  assert.equal(tampered.status, 400);
  assert.equal(tampered.json.status, 'FAILED');

  const tc = new BitTeachingCenterClient(new BitHttpClient(async () => false));
  tc.activeWebVpn = true;
  tc.transport.setCookie('CASTGC', 'tgt-1', 'sso.bit.edu.cn');
  const exported = tc.exportSessionState();
  const tc2 = new BitTeachingCenterClient(new BitHttpClient(async () => false));
  tc2.importSessionState(exported);
  assert.equal(tc2.activeWebVpn, true);
  assert.equal(tc2.transport.cookieValue('CASTGC', 'sso.bit.edu.cn'), 'tgt-1');
});
