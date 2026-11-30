import { BitTeachingCenterClient } from './bitClient.js';
import { isValidDateStr } from '../public/js/domain/bitCalendar.js';
import { validateSettings } from '../public/js/domain/eventRules.js';
import { MESSAGE_MAX_CHARS, MessageJsonCodec } from '../public/js/domain/messageCodec.js';

export const APP_VERSION = '1.8.1';
export const SESSION_TTL_MS = 15 * 60 * 1000;
const SESSION_TOKEN_PREFIX = 'v1.';
const SESSION_EXPIRED_MSG = '登录会话已过期，请重新登录';

const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

function bytesToBase64Url(bytes) {
  let bin = '';
  for (let i = 0; i < bytes.length; i++) {
    bin += String.fromCharCode(bytes[i]);
  }
  return btoa(bin).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
}

function base64UrlToBytes(raw) {
  const padded = String(raw).replaceAll('-', '+').replaceAll('_', '/') + '==='.slice((raw.length + 3) % 4);
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) {
    out[i] = bin.charCodeAt(i);
  }
  return out;
}

async function deriveAesKey(secret) {
  const digest = await globalThis.crypto.subtle.digest('SHA-256', textEncoder.encode(String(secret)));
  return globalThis.crypto.subtle.importKey('raw', digest, { name: 'AES-GCM' }, false, ['encrypt', 'decrypt']);
}

export async function sealSessionPayload(secret, payload) {
  const key = await deriveAesKey(secret);
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12));
  const plain = textEncoder.encode(JSON.stringify(payload));
  const cipherBuf = await globalThis.crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, plain);
  const combined = new Uint8Array(iv.length + cipherBuf.byteLength);
  combined.set(iv, 0);
  combined.set(new Uint8Array(cipherBuf), iv.length);
  return SESSION_TOKEN_PREFIX + bytesToBase64Url(combined);
}

export async function unsealSessionPayload(secret, token) {
  if (typeof token !== 'string' || !token.startsWith(SESSION_TOKEN_PREFIX)) return null;
  try {
    const combined = base64UrlToBytes(token.slice(SESSION_TOKEN_PREFIX.length));
    if (combined.length < 28) return null;
    const iv = combined.subarray(0, 12);
    const ciphertext = combined.subarray(12);
    const key = await deriveAesKey(secret);
    const plainBuf = await globalThis.crypto.subtle.decrypt({ name: 'AES-GCM', iv }, key, ciphertext);
    const parsed = JSON.parse(textDecoder.decode(plainBuf));
    if (!parsed || parsed.v !== 1 || typeof parsed.exp !== 'number' || parsed.exp <= Date.now()) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

function stripPendingForSeal(pending) {
  if (!pending) return null;
  const data = pending.data ? { ...pending.data } : null;
  if (data?.challenge) {
    const { imageDataUrl: _omitted, ...restChallenge } = data.challenge;
    data.challenge = restChallenge;
  }
  return { type: pending.type, data };
}

function restorePendingData(data) {
  if (!data) return null;
  const restored = { ...data };
  if (restored.challenge) {
    const ch = { ...restored.challenge };
    if (ch.page) {
      const page = { ...ch.page };
      if (typeof page.formAction === 'string') {
        try {
          page.formAction = new URL(page.formAction);
        } catch {
          // Leave string intact; BitHttpClient resolves URL or rejects cleanly.
        }
      }
      ch.page = page;
    }
    restored.challenge = ch;
  }
  return restored;
}

export function formatStepResponse(sessionId, step) {
  if (step.status === 'CAPTCHA') {
    return {
      sessionId,
      status: 'CAPTCHA',
      imageDataUrl: step.pending.challenge.imageDataUrl,
    };
  }
  if (step.status === 'SMS') {
    return {
      sessionId,
      status: 'SMS',
      maskedPhone: step.pending.challenge.maskedPhone,
    };
  }
  if (step.status === 'SUCCESS') {
    return {
      sessionId,
      status: 'SUCCESS',
      plan: step.plan,
      semesterLabels: step.semesterLabels,
      usedWebVpn: step.usedWebVpn,
    };
  }
  return {
    sessionId,
    status: 'FAILED',
    reason: step.reason || 'NETWORK',
    message: step.message || '同步失败，请重试',
  };
}

export async function callDeepSeekApi(apiKey, input) {
  const payload = JSON.stringify({
    model: 'deepseek-flash',
    stream: false,
    thinking: { type: 'disabled' },
    max_tokens: 4096,
    response_format: { type: 'json_object' },
    messages: [
      { role: 'system', content: MessageJsonCodec.instructions },
      { role: 'user', content: JSON.stringify(MessageJsonCodec.payload(input)) },
    ],
  });

  let resp;
  try {
    resp = await fetch('https://api.deepseek.com/chat/completions', {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${apiKey}`,
        'Content-Type': 'application/json',
      },
      body: payload,
      signal: AbortSignal.timeout(45_000),
    });
  } catch {
    throw new Error('NETWORK');
  }

  if (resp.status === 401 || resp.status === 403) throw new Error('AUTH');
  if (resp.status === 402 || resp.status === 429) throw new Error('RATE_LIMIT');
  if (resp.status !== 200) throw new Error('NETWORK');

  const contentLen = Number.parseInt(resp.headers.get('content-length') || '', 10);
  if (!Number.isNaN(contentLen) && contentLen > 131_072) {
    if (resp.body) await resp.body.cancel().catch(() => {});
    throw new Error('RESPONSE');
  }
  const text = await resp.text();
  if (textEncoder.encode(text).length > 131_072) {
    throw new Error('RESPONSE');
  }
  try {
    return MessageJsonCodec.decodeEnvelope(text, input);
  } catch {
    throw new Error('RESPONSE');
  }
}

export async function readWebJsonBody(request, maxBytes = 64_000) {
  const contentLen = Number.parseInt(request.headers.get('content-length') || '', 10);
  if (!Number.isNaN(contentLen) && contentLen > maxBytes) {
    throw new Error('BODY_TOO_LARGE');
  }
  let text = '';
  if (request.body) {
    const reader = request.body.getReader();
    const chunks = [];
    let total = 0;
    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        total += value.byteLength;
        if (total > maxBytes) {
          await reader.cancel().catch(() => {});
          throw new Error('BODY_TOO_LARGE');
        }
        chunks.push(textDecoder.decode(value, { stream: true }));
      }
      chunks.push(textDecoder.decode());
      text = chunks.join('');
    } finally {
      reader.releaseLock();
    }
  } else {
    text = await request.text();
    if (textEncoder.encode(text).length > maxBytes) {
      throw new Error('BODY_TOO_LARGE');
    }
  }
  try {
    return text ? JSON.parse(text) : {};
  } catch {
    throw new Error('INVALID_JSON');
  }
}

export function createApiHandler({
  clientFactory = () => new BitTeachingCenterClient(),
  aiExtractor = callDeepSeekApi,
  stateless = false,
  sessionSecret = '',
} = {}) {
  const sessions = new Map();

  function pruneSessions() {
    const cutoff = Date.now() - SESSION_TTL_MS;
    for (const [id, entry] of sessions.entries()) {
      if (entry.updatedAt < cutoff) {
        entry.client.clearSession();
        sessions.delete(id);
      }
    }
  }

  function getOrCreateMemorySession(sessionId) {
    pruneSessions();
    if (sessionId && sessions.has(sessionId)) {
      const existing = sessions.get(sessionId);
      existing.updatedAt = Date.now();
      return { id: sessionId, entry: existing };
    }
    const id = globalThis.crypto.randomUUID();
    const entry = { client: clientFactory(), pending: null, updatedAt: Date.now() };
    sessions.set(id, entry);
    return { id, entry };
  }

  function resolveSecret(runtimeOpts) {
    if (runtimeOpts?.sessionSecret) return runtimeOpts.sessionSecret;
    if (sessionSecret) return sessionSecret;
    if (!globalThis.__qingkeFallbackSecret) {
      const rnd = globalThis.crypto.getRandomValues(new Uint8Array(32));
      globalThis.__qingkeFallbackSecret = bytesToBase64Url(rnd);
    }
    return globalThis.__qingkeFallbackSecret;
  }

  async function sealClientSession(secret, client, pending) {
    return sealSessionPayload(secret, {
      v: 1,
      exp: Date.now() + SESSION_TTL_MS,
      clientState: typeof client.exportSessionState === 'function' ? client.exportSessionState() : null,
      pending: stripPendingForSeal(pending),
    });
  }

  async function loadChallengeContext(body, expectedType, useStateless, secret) {
    if (useStateless) {
      const sealed = await unsealSessionPayload(secret, body.sessionId);
      if (!sealed || sealed.pending?.type !== expectedType) return null;
      const client = clientFactory();
      if (typeof client.importSessionState === 'function') {
        client.importSessionState(sealed.clientState);
      }
      return {
        client,
        pending: { type: sealed.pending.type, data: restorePendingData(sealed.pending.data) },
        async persist(nextPending) {
          return sealClientSession(secret, client, nextPending);
        },
      };
    }

    const entry = body.sessionId ? sessions.get(body.sessionId) : null;
    if (!entry || entry.pending?.type !== expectedType) return null;
    return {
      client: entry.client,
      pending: entry.pending,
      async persist(nextPending) {
        entry.pending = nextPending;
        entry.updatedAt = Date.now();
        return body.sessionId;
      },
    };
  }

  async function handle({ method, pathname, readJson }, runtimeOpts = {}) {
    const useStateless = runtimeOpts.stateless ?? stateless;
    const secret = useStateless ? resolveSecret(runtimeOpts) : '';

    if (method === 'GET' && pathname === '/api/health') {
      return { status: 200, data: { ok: true, school: 'bit', version: APP_VERSION } };
    }

    if (method === 'POST' && pathname === '/api/bit/login') {
      const body = await readJson();
      const account = String(body.account || '').trim();
      const password = String(body.password || '');
      const route = ['AUTO', 'CAMPUS', 'WEBVPN'].includes(body.route) ? body.route : 'AUTO';
      const settings = body.settings;
      if (!account || !password) {
        return { status: 400, data: { status: 'FAILED', reason: 'INVALID_CREDENTIALS', message: '请输入学号和密码' } };
      }
      if (!settings || validateSettings(settings) !== null) {
        return { status: 400, data: { status: 'FAILED', reason: 'PROTOCOL', message: '学期设置无效，请先检查设置' } };
      }

      let client;
      let finishLoginSession;
      if (useStateless) {
        client = clientFactory();
        if (body.sessionId && body.reuseSession) {
          const sealed = await unsealSessionPayload(secret, body.sessionId);
          if (sealed?.clientState && typeof client.importSessionState === 'function') {
            client.importSessionState(sealed.clientState);
            const cached = await client.tryFetchWithSession(settings);
            if (cached) {
              const nextId = await sealClientSession(secret, client, null);
              return { status: 200, data: formatStepResponse(nextId, cached) };
            }
          }
        }
        finishLoginSession = (pending) => sealClientSession(secret, client, pending);
      } else {
        const { id, entry } = getOrCreateMemorySession(body.sessionId);
        entry.pending = null;
        client = entry.client;
        if (body.reuseSession) {
          const cached = await client.tryFetchWithSession(settings);
          if (cached) return { status: 200, data: formatStepResponse(id, cached) };
        }
        finishLoginSession = async (pending) => {
          entry.pending = pending;
          entry.updatedAt = Date.now();
          return id;
        };
      }

      const step = await client.loginAndFetch(account, password, settings, route, true);
      const nextPending = step.status === 'CAPTCHA' || step.status === 'SMS' ? { type: step.status, data: step.pending } : null;
      const nextId = await finishLoginSession(nextPending);
      return { status: 200, data: formatStepResponse(nextId, step) };
    }

    if (method === 'POST' && pathname === '/api/bit/captcha/refresh') {
      const body = await readJson();
      const ctx = await loadChallengeContext(body, 'CAPTCHA', useStateless, secret);
      if (!ctx) {
        return { status: 400, data: { status: 'FAILED', reason: 'PROTOCOL', message: SESSION_EXPIRED_MSG } };
      }
      const refreshed = await ctx.client.refreshCaptcha(ctx.pending.data);
      if (!refreshed) {
        const nextId = await ctx.persist(ctx.pending);
        return {
          status: 200,
          data: { sessionId: nextId, status: 'FAILED', reason: 'NETWORK', message: '未能刷新验证码，请重新发起登录' },
        };
      }
      const nextId = await ctx.persist({ type: 'CAPTCHA', data: refreshed });
      return {
        status: 200,
        data: {
          sessionId: nextId,
          status: 'CAPTCHA',
          imageDataUrl: refreshed.challenge.imageDataUrl,
        },
      };
    }

    if (method === 'POST' && (pathname === '/api/bit/captcha/submit' || pathname === '/api/bit/sms/submit')) {
      const isSms = pathname === '/api/bit/sms/submit';
      const body = await readJson();
      const ctx = await loadChallengeContext(body, isSms ? 'SMS' : 'CAPTCHA', useStateless, secret);
      if (!ctx) {
        return { status: 400, data: { status: 'FAILED', reason: 'PROTOCOL', message: SESSION_EXPIRED_MSG } };
      }
      const step = isSms
        ? await ctx.client.continueWithSms(ctx.pending.data, String(body.code || ''), body.trustDevice !== false)
        : await ctx.client.continueWithCaptcha(ctx.pending.data, String(body.code || ''));
      let nextPending = ctx.pending;
      if (step.status === 'CAPTCHA' || step.status === 'SMS') {
        nextPending = { type: step.status, data: step.pending };
      } else if (step.status === 'SUCCESS') {
        nextPending = null;
      }
      const nextId = await ctx.persist(nextPending);
      return { status: 200, data: formatStepResponse(nextId, step) };
    }

    if (method === 'POST' && pathname === '/api/bit/session/cancel') {
      const body = await readJson();
      if (!useStateless && body.sessionId && sessions.has(body.sessionId)) {
        sessions.get(body.sessionId).client.clearSession();
        sessions.delete(body.sessionId);
      }
      return { status: 200, data: { ok: true } };
    }

    if (method === 'POST' && pathname === '/api/ai/extract') {
      const body = await readJson();
      const apiKey = String(body.apiKey || '').trim();
      const text = String(body.text || '');
      const date = String(body.date || '');
      if (!apiKey) return { status: 400, data: { ok: false, issue: 'KEY_REQUIRED' } };
      if (!text.trim() || text.length > MESSAGE_MAX_CHARS || !isValidDateStr(date)) {
        return { status: 400, data: { ok: false, issue: 'INPUT' } };
      }
      try {
        const suggestions = await aiExtractor(apiKey, { text, date });
        return { status: 200, data: { ok: true, suggestions } };
      } catch (err) {
        return { status: 200, data: { ok: false, issue: err.message || 'NETWORK' } };
      }
    }

    return { status: 404, data: { ok: false, message: 'API route not found' } };
  }

  async function handleWebRequest(request, runtimeOpts = {}) {
    try {
      const url = new URL(request.url);
      const pathname = decodeURIComponent(url.pathname);
      const result = await handle(
        {
          method: request.method,
          pathname,
          readJson: () => readWebJsonBody(request),
        },
        runtimeOpts
      );
      return new Response(JSON.stringify(result.data), {
        status: result.status,
        headers: {
          'Content-Type': 'application/json; charset=utf-8',
          'Cache-Control': 'no-store',
        },
      });
    } catch (err) {
      if (err.message === 'INVALID_JSON' || err.message === 'BODY_TOO_LARGE') {
        return new Response(JSON.stringify({ status: 'FAILED', reason: 'PROTOCOL', message: '请求格式无效' }), {
          status: 400,
          headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' },
        });
      }
      return new Response(JSON.stringify({ status: 'FAILED', reason: 'NETWORK', message: '服务内部异常' }), {
        status: 500,
        headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' },
      });
    }
  }

  function closeAllSessions() {
    for (const entry of sessions.values()) entry.client.clearSession();
    sessions.clear();
  }

  return { handle, handleWebRequest, closeAllSessions };
}
