export const BitEndpoints = {
  SSO_ORIGIN: 'https://sso.bit.edu.cn',
  WEBVPN_ORIGIN: 'https://webvpn.bit.edu.cn',
  WEBVPN_CALLBACK: 'https://webvpn.bit.edu.cn/login?cas_login=true',
  JXZX_ORIGIN: 'https://jxzxehall.bit.edu.cn',
  JXZX_APP_ORIGIN: 'https://jxzxehallapp.bit.edu.cn',
  TIMETABLE_LANDING: 'https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/*default/index.do',
  TIMETABLE_APP_CONFIG: '/jwapp/sys/funauthapp/api/getAppConfig/wdkbby-5959167891382285.do',
  TIMETABLE_I18N: '/jwapp/i18n.do?appName=wdkbby&EMAP_LANG=zh',
  TIMETABLE_FIRST_DAY: '/jwapp/sys/wdkbby/wdkbByController/cxzkbrq.do',
  TIMETABLE_COURSES: '/jwapp/sys/wdkbby/modules/xskcb/cxxszhxqkb.do',
  CAMPUS_PROBE_HOST: 'jwms.bit.edu.cn',
  ALLOWED_HOSTS: new Set([
    'sso.bit.edu.cn',
    'webvpn.bit.edu.cn',
    'jxzxehall.bit.edu.cn',
    'jxzxehallapp.bit.edu.cn',
  ]),

  jxzxAuthEntry() {
    return `${this.JXZX_ORIGIN}/auth-protocol-core/login?service=${this.urlEncode(this.TIMETABLE_LANDING)}`;
  },

  allowed(rawOrUrl) {
    let uri;
    try {
      uri = rawOrUrl instanceof URL ? rawOrUrl : new URL(rawOrUrl);
    } catch {
      return false;
    }
    const host = uri.hostname.toLowerCase();
    return (
      uri.protocol === 'https:' &&
      !uri.username &&
      !uri.password &&
      (!uri.port || uri.port === '443') &&
      (this.ALLOWED_HOSTS.has(host) || host.endsWith('.bit.edu.cn'))
    );
  },

  urlEncode(value) {
    return encodeURIComponent(String(value));
  },

  formEncode(fields) {
    const params = new URLSearchParams();
    for (const [k, v] of Object.entries(fields || {})) {
      params.append(k, String(v ?? ''));
    }
    return params.toString();
  },
};

export const USER_AGENT =
  'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36';

export const DEFAULT_HEADERS = {
  'User-Agent': USER_AGENT,
  'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.7',
};

export const HTML_HEADERS = {
  Accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
  'Upgrade-Insecure-Requests': '1',
};

export const AJAX_HEADERS = {
  Accept: 'application/json, text/javascript, */*; q=0.01',
  'Cache-Control': 'no-cache',
  Pragma: 'no-cache',
  'X-Requested-With': 'XMLHttpRequest',
};

export class BitHttpResponse {
  constructor(status, url, contentType, location, buffer) {
    this.status = status;
    this.url = url instanceof URL ? url : new URL(url);
    this.contentType = contentType || '';
    this.location = location || null;
    this.bytes = buffer || Buffer.alloc(0);
  }

  get isRedirect() {
    return [301, 302, 303, 307, 308].includes(this.status);
  }

  text() {
    const match = /charset\s*=\s*"?([\w-]+)/i.exec(this.contentType);
    const charset = match ? match[1] : 'utf-8';
    try {
      return new TextDecoder(charset).decode(this.bytes);
    } catch {
      return this.bytes.toString('utf8');
    }
  }

  resolvedLocation() {
    if (!this.location || !this.location.trim()) return null;
    try {
      return new URL(this.location, this.url);
    } catch {
      return null;
    }
  }
}

async function defaultCampusProbe(host = BitEndpoints.CAMPUS_PROBE_HOST, timeoutMs = 1500) {
  if (globalThis.navigator?.userAgent === 'Cloudflare-Workers') return false;
  try {
    const { default: dns } = await import('node:dns');
    return await new Promise((resolve) => {
      let settled = false;
      const finish = (ok) => {
        if (!settled) {
          settled = true;
          resolve(ok);
        }
      };
      const timer = setTimeout(() => finish(false), timeoutMs);
      dns.lookup(host, (err) => {
        clearTimeout(timer);
        finish(!err);
      });
    });
  } catch {
    return false;
  }
}

function defaultPathFor(urlPath) {
  if (!urlPath || !urlPath.startsWith('/')) return '/';
  if (urlPath === '/') return '/';
  const idx = urlPath.lastIndexOf('/');
  return idx <= 0 ? '/' : urlPath.slice(0, idx);
}

export class BitHttpClient {
  constructor(campusProbe = defaultCampusProbe) {
    this.campusProbe = campusProbe;
    this.cookies = new Map(); // key: `${domain}\t${path}\t${name}`
  }

  async get(url, headers = {}, followRedirects = false) {
    return this.execute('GET', url, null, null, headers, followRedirects);
  }

  async postForm(url, fields, headers = {}, followRedirects = false) {
    const body = BitEndpoints.formEncode(fields);
    return this.execute('POST', url, body, 'application/x-www-form-urlencoded; charset=UTF-8', headers, followRedirects);
  }

  async postRaw(url, body, contentType = 'application/json; charset=UTF-8', headers = {}, followRedirects = false) {
    return this.execute('POST', url, body, contentType, headers, followRedirects);
  }

  cookieValue(name, host = null) {
    const now = Date.now();
    const targetHost = host ? host.toLowerCase() : null;
    for (const c of this.cookies.values()) {
      if (c.expiresAt && c.expiresAt <= now) continue;
      if (c.name !== name || !c.value) continue;
      if (!targetHost || this.#domainMatches(targetHost, c.domain, c.hostOnly)) {
        return c.value;
      }
    }
    return null;
  }

  setCookie(name, value, domain, path = '/') {
    const cleanDomain = domain.replace(/^\.+/, '').toLowerCase();
    const key = `${cleanDomain}\t${path}\t${name}`;
    this.cookies.set(key, {
      name,
      value,
      domain: cleanDomain,
      path,
      hostOnly: false,
      expiresAt: null,
    });
  }

  hasValidCookie(domain, names) {
    const now = Date.now();
    const cleanDomain = domain.replace(/^\.+/, '').toLowerCase();
    for (const c of this.cookies.values()) {
      if (c.expiresAt && c.expiresAt <= now) continue;
      if (names.includes(c.name) && c.value && c.domain === cleanDomain) {
        return true;
      }
    }
    return false;
  }

  clearCookies() {
    this.cookies.clear();
  }

  exportCookies() {
    const now = Date.now();
    const out = [];
    for (const c of this.cookies.values()) {
      if (c.expiresAt && c.expiresAt <= now) continue;
      out.push({
        name: c.name,
        value: c.value,
        domain: c.domain,
        path: c.path,
        hostOnly: Boolean(c.hostOnly),
        expiresAt: c.expiresAt ?? null,
      });
    }
    return out;
  }

  importCookies(entries) {
    this.cookies.clear();
    if (!Array.isArray(entries)) return;
    const now = Date.now();
    for (const c of entries) {
      if (!c?.name || !c?.domain) continue;
      if (c.expiresAt && c.expiresAt <= now) continue;
      const domain = String(c.domain).replace(/^\.+/, '').toLowerCase();
      const path = typeof c.path === 'string' && c.path.startsWith('/') ? c.path : '/';
      const key = `${domain}\t${path}\t${c.name}`;
      this.cookies.set(key, {
        name: String(c.name),
        value: String(c.value ?? ''),
        domain,
        path,
        hostOnly: Boolean(c.hostOnly),
        expiresAt: typeof c.expiresAt === 'number' ? c.expiresAt : null,
      });
    }
  }

  async isCampusNetwork() {
    try {
      return await this.campusProbe();
    } catch {
      return false;
    }
  }

  #domainMatches(reqHost, cookieDomain, hostOnly) {
    if (hostOnly) return reqHost === cookieDomain;
    return reqHost === cookieDomain || reqHost.endsWith(`.${cookieDomain}`);
  }

  #cookieHeaderFor(urlObj) {
    const now = Date.now();
    const reqHost = urlObj.hostname.toLowerCase();
    const reqPath = urlObj.pathname || '/';
    const matched = [];
    for (const [key, c] of this.cookies.entries()) {
      if (c.expiresAt && c.expiresAt <= now) {
        this.cookies.delete(key);
        continue;
      }
      if (!this.#domainMatches(reqHost, c.domain, c.hostOnly)) continue;
      if (reqPath !== c.path && !reqPath.startsWith(c.path.endsWith('/') ? c.path : `${c.path}/`)) continue;
      matched.push(c);
    }
    matched.sort((a, b) => b.path.length - a.path.length);
    return matched.map((c) => `${c.name}=${c.value}`).join('; ');
  }

  #storeSetCookies(urlObj, setCookieHeaders) {
    if (!Array.isArray(setCookieHeaders)) return;
    const reqHost = urlObj.hostname.toLowerCase();
    const now = Date.now();
    for (const raw of setCookieHeaders) {
      const parts = String(raw).split(';').map((s) => s.trim());
      if (parts.length === 0) continue;
      const eq = parts[0].indexOf('=');
      if (eq <= 0) continue;
      const name = parts[0].slice(0, eq).trim();
      const value = parts[0].slice(eq + 1).trim();
      let domain = reqHost;
      let hostOnly = true;
      let path = defaultPathFor(urlObj.pathname);
      let expiresAt = null;
      let maxAgeSet = false;
      for (const attr of parts.slice(1)) {
        const idx = attr.indexOf('=');
        const k = (idx < 0 ? attr : attr.slice(0, idx)).trim().toLowerCase();
        const v = idx < 0 ? '' : attr.slice(idx + 1).trim();
        if (k === 'domain' && v) {
          const clean = v.replace(/^\.+/, '').toLowerCase();
          if (reqHost === clean || reqHost.endsWith(`.${clean}`)) {
            domain = clean;
            hostOnly = false;
          }
        } else if (k === 'path' && v.startsWith('/')) {
          path = v;
        } else if (k === 'max-age') {
          const sec = Number.parseInt(v, 10);
          if (!Number.isNaN(sec)) {
            expiresAt = sec <= 0 ? 1 : now + sec * 1000;
            maxAgeSet = true;
          }
        } else if (k === 'expires' && !maxAgeSet) {
          const parsed = Date.parse(v);
          if (!Number.isNaN(parsed)) expiresAt = parsed;
        }
      }
      const key = `${domain}\t${path}\t${name}`;
      if (expiresAt !== null && expiresAt <= now) {
        this.cookies.delete(key);
      } else {
        this.cookies.set(key, { name, value, domain, path, hostOnly, expiresAt });
      }
    }
  }

  async execute(initialMethod, start, initialBody, contentType, headers, followRedirects) {
    let currentUrl = start instanceof URL ? start : new URL(start);
    let method = initialMethod;
    let body = initialBody;
    let bodyContentType = contentType;
    for (let step = 0; step < 12; step++) {
      if (!BitEndpoints.allowed(currentUrl)) {
        throw new Error(`Blocked non-BIT URL: ${currentUrl.hostname}`);
      }
      const response = await this.#sendSingle(method, currentUrl, body, bodyContentType, headers);
      if (!followRedirects || !response.isRedirect) return response;
      if (body !== null && response.status !== 302 && response.status !== 303) {
        throw new Error(`Refused redirect with POST body (${response.status})`);
      }
      const next = response.resolvedLocation();
      if (!next) throw new Error('Redirect missing Location header');
      currentUrl = next;
      method = 'GET';
      body = null;
      bodyContentType = null;
    }
    throw new Error('Too many redirects');
  }

  async #sendSingle(method, urlObj, body, contentType, extraHeaders) {
    const headers = { ...DEFAULT_HEADERS, ...extraHeaders };
    const cookieStr = this.#cookieHeaderFor(urlObj);
    if (cookieStr) headers.Cookie = cookieStr;
    const hasBody = body !== null && body !== undefined && method !== 'GET' && method !== 'HEAD';
    if (hasBody && contentType) {
      headers['Content-Type'] = contentType;
    }

    const res = await fetch(urlObj.toString(), {
      method,
      headers,
      body: hasBody ? String(body) : undefined,
      redirect: 'manual',
      signal: AbortSignal.timeout(22_000),
    });

    const setCookies =
      typeof res.headers.getSetCookie === 'function'
        ? res.headers.getSetCookie()
        : res.headers.get('set-cookie')
          ? [res.headers.get('set-cookie')]
          : [];
    this.#storeSetCookies(urlObj, setCookies);

    const contentLen = Number.parseInt(res.headers.get('content-length') || '', 10);
    if (!Number.isNaN(contentLen) && contentLen > 2_000_000) {
      if (res.body) await res.body.cancel().catch(() => {});
      throw new Error('Response exceeds size limit');
    }

    const chunks = [];
    let total = 0;
    if (res.body) {
      const reader = res.body.getReader();
      try {
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          total += value.byteLength;
          if (total > 2_000_000) {
            await reader.cancel().catch(() => {});
            throw new Error('Response exceeds size limit');
          }
          chunks.push(Buffer.from(value.buffer, value.byteOffset, value.byteLength));
        }
      } finally {
        reader.releaseLock();
      }
    }

    return new BitHttpResponse(
      res.status || 0,
      urlObj,
      res.headers.get('content-type') || '',
      res.headers.get('location') || null,
      Buffer.concat(chunks)
    );
  }
}
