import { MessageJsonCodec } from './domain/messageCodec.js';

function resolveBase(relayUrl) {
  const custom = String(relayUrl || '').trim().replace(/\/+$/, '');
  if (custom) return custom;
  if (globalThis.location && globalThis.location.protocol.startsWith('http')) {
    return '';
  }
  return '';
}

async function postJson(url, payload) {
  const resp = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  const data = await resp.json().catch(() => null);
  if (!data) throw new Error('服务响应格式无效');
  return data;
}

export const WebApi = {
  async checkHealth(relayUrl = '') {
    const base = resolveBase(relayUrl);
    try {
      const controller = new AbortController();
      const t = setTimeout(() => controller.abort(), 2500);
      const resp = await fetch(`${base}/api/health`, { signal: controller.signal, cache: 'no-store' });
      clearTimeout(t);
      if (!resp.ok) return { online: false };
      const data = await resp.json();
      return { online: Boolean(data?.ok), school: data?.school };
    } catch {
      return { online: false };
    }
  },

  bitLogin(relayUrl, payload) {
    return postJson(`${resolveBase(relayUrl)}/api/bit/login`, payload);
  },

  bitCaptchaRefresh(relayUrl, sessionId) {
    return postJson(`${resolveBase(relayUrl)}/api/bit/captcha/refresh`, { sessionId });
  },

  bitCaptchaSubmit(relayUrl, sessionId, code) {
    return postJson(`${resolveBase(relayUrl)}/api/bit/captcha/submit`, { sessionId, code });
  },

  bitSmsSubmit(relayUrl, sessionId, code, trustDevice) {
    return postJson(`${resolveBase(relayUrl)}/api/bit/sms/submit`, { sessionId, code, trustDevice });
  },

  bitSessionCancel(relayUrl, sessionId) {
    if (!sessionId) return Promise.resolve();
    return postJson(`${resolveBase(relayUrl)}/api/bit/session/cancel`, { sessionId }).catch(() => {});
  },

  async extractMessages({ apiKey, input, relayUrl = '', signal }) {
    const token = String(apiKey || '').trim();
    if (!token) throw new Error('KEY_REQUIRED');

    // Call DeepSeek directly from browser first (verified CORS enabled), fallback to local relay if available
    try {
      const resp = await fetch('https://api.deepseek.com/chat/completions', {
        method: 'POST',
        signal,
        headers: {
          Authorization: `Bearer ${token}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          model: 'deepseek-flash',
          stream: false,
          thinking: { type: 'disabled' },
          max_tokens: 4096,
          response_format: { type: 'json_object' },
          messages: [
            { role: 'system', content: MessageJsonCodec.instructions },
            { role: 'user', content: JSON.stringify(MessageJsonCodec.payload(input)) },
          ],
        }),
      });
      if (resp.status === 401 || resp.status === 403) throw new Error('AUTH');
      if (resp.status === 402 || resp.status === 429) throw new Error('RATE_LIMIT');
      if (!resp.ok) throw new Error('NETWORK');
      const text = await resp.text();
      if (text.length > 131_072) throw new Error('RESPONSE');
      return MessageJsonCodec.decodeEnvelope(text, input);
    } catch (err) {
      if (signal?.aborted) throw new Error('CANCELLED');
      if (['AUTH', 'RATE_LIMIT', 'RESPONSE', 'KEY_REQUIRED'].includes(err.message)) {
        throw err;
      }
      // Try server relay if online
      const health = await this.checkHealth(relayUrl);
      if (!health.online) throw new Error('NETWORK');
      const res = await fetch(`${resolveBase(relayUrl)}/api/ai/extract`, {
        method: 'POST',
        signal,
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ apiKey: token, text: input.text, date: input.date }),
      });
      const data = await res.json().catch(() => null);
      if (!data?.ok) throw new Error(data?.issue || 'NETWORK');
      return data.suggestions;
    }
  },
};
