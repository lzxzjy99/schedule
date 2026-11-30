import { BitAcademicCalendar, dayOfWeekIso, parseDateParts } from '../public/js/domain/bitCalendar.js';
import { BitJsonCourseParser } from '../public/js/domain/bitParsers.js';
import { BitWebVpnUrl } from './bitCrypto.js';
import { AJAX_HEADERS, BitEndpoints, BitHttpClient, HTML_HEADERS } from './bitHttp.js';
import { BitSsoClient } from './bitSso.js';

const WEBVPN_TICKET_COOKIES = ['wengine_vpn_ticket', 'wengine_vpn_ticketwebvpn_bit_edu_cn'];

export class BitSyncException extends Error {
  constructor(reason, message) {
    super(message);
    this.reason = reason;
  }
}

export class BitTeachingCenterClient {
  constructor(transport = new BitHttpClient(), sso = null) {
    this.transport = transport;
    this.sso = sso || new BitSsoClient(transport);
    this.activeWebVpn = null;
  }

  clearSession() {
    this.activeWebVpn = null;
    this.transport.clearCookies();
  }

  exportSessionState() {
    return {
      activeWebVpn: this.activeWebVpn,
      cookies: typeof this.transport.exportCookies === 'function' ? this.transport.exportCookies() : [],
    };
  }

  importSessionState(state) {
    this.activeWebVpn = typeof state?.activeWebVpn === 'boolean' ? state.activeWebVpn : null;
    if (typeof this.transport.importCookies === 'function') {
      this.transport.importCookies(state?.cookies || []);
    }
  }

  async tryFetchWithSession(settings) {
    if (this.activeWebVpn === null) return null;
    try {
      const parsed = await this.#fetchTimetable(settings, this.activeWebVpn);
      return { status: 'SUCCESS', plan: parsed.plan, semesterLabels: parsed.semesterLabels, usedWebVpn: this.activeWebVpn };
    } catch {
      return null;
    }
  }

  async loginAndFetch(username, password, settings, route = 'AUTO', allowInteractiveChallenge = true) {
    const preferredWebVpn =
      route === 'CAMPUS' ? false : route === 'WEBVPN' ? true : !(await this.transport.isCampusNetwork());
    const first = await this.#runRoute(username, password, settings, preferredWebVpn, allowInteractiveChallenge);
    if (route === 'AUTO' && first.status === 'FAILED' && first.reason === 'NETWORK') {
      this.transport.clearCookies();
      return this.#runRoute(username, password, settings, !preferredWebVpn, allowInteractiveChallenge);
    }
    return first;
  }

  async refreshCaptcha(pending) {
    const refreshed = await this.sso.refreshCaptcha(pending.challenge);
    if (!refreshed) return null;
    return { ...pending, challenge: refreshed };
  }

  async continueWithCaptcha(pending, captchaCode) {
    const auth = await this.sso.submitCaptcha(pending.challenge, captchaCode);
    if (auth.status === 'AUTHENTICATED') {
      return this.#completeAfterAuth(pending.phase, auth.callbackUrl, pending.webVpn, pending.username, pending.password, pending.settings);
    }
    if (auth.status === 'CAPTCHA') {
      return { status: 'CAPTCHA', pending: { ...pending, challenge: auth.challenge } };
    }
    if (auth.status === 'SMS') {
      return {
        status: 'SMS',
        pending: {
          phase: pending.phase,
          webVpn: pending.webVpn,
          username: pending.username,
          password: pending.password,
          settings: pending.settings,
          challenge: auth.challenge,
        },
      };
    }
    return auth;
  }

  async continueWithSms(pending, smsCode, trustDevice = true) {
    const auth = await this.sso.submitSmsCode(pending.challenge, smsCode, trustDevice);
    if (auth.status === 'AUTHENTICATED') {
      return this.#completeAfterAuth(pending.phase, auth.callbackUrl, pending.webVpn, pending.username, pending.password, pending.settings);
    }
    if (auth.status === 'CAPTCHA') {
      return {
        status: 'CAPTCHA',
        pending: {
          phase: pending.phase,
          webVpn: pending.webVpn,
          username: pending.username,
          password: pending.password,
          settings: pending.settings,
          challenge: auth.challenge,
        },
      };
    }
    if (auth.status === 'SMS') {
      return { ...pending, challenge: auth.challenge };
    }
    return auth;
  }

  async #runRoute(username, password, settings, webVpn, allowInteractiveChallenge) {
    try {
      if (webVpn) {
        const fingerprint = globalThis.crypto.randomUUID().replace(/-/g, '');
        const fpResp = await this.transport.get(
          new URL(`${BitEndpoints.WEBVPN_ORIGIN}/set-fingerprint?fingerprint=${fingerprint}`),
          HTML_HEADERS,
          false
        );
        if (!fpResp.isRedirect && fpResp.status >= 500) {
          return { status: 'FAILED', reason: 'NETWORK', message: `无法连接学校 WebVPN（HTTP ${fpResp.status}）` };
        }
        const vpnAuth = await this.sso.startPasswordLogin(
          username,
          password,
          BitEndpoints.WEBVPN_CALLBACK,
          allowInteractiveChallenge
        );
        if (vpnAuth.status === 'AUTHENTICATED') {
          await this.#completeWebVpnCallback(vpnAuth.callbackUrl);
        } else if (vpnAuth.status === 'CAPTCHA') {
          return {
            status: 'CAPTCHA',
            pending: { phase: 'WEBVPN', webVpn: true, username, password, settings, challenge: vpnAuth.challenge },
          };
        } else if (vpnAuth.status === 'SMS') {
          return {
            status: 'SMS',
            pending: { phase: 'WEBVPN', webVpn: true, username, password, settings, challenge: vpnAuth.challenge },
          };
        } else {
          return vpnAuth;
        }
      }
      return await this.#authenticateTeachingCenter(username, password, settings, webVpn, allowInteractiveChallenge);
    } catch (err) {
      if (err instanceof BitSyncException) return { status: 'FAILED', reason: err.reason, message: err.message };
      return { status: 'FAILED', reason: 'NETWORK', message: '连接学校教务服务失败，请检查网络或切换线路' };
    }
  }

  async #completeAfterAuth(phase, callbackUrl, webVpn, username, password, settings) {
    try {
      if (phase === 'WEBVPN') {
        await this.#completeWebVpnCallback(callbackUrl);
        return await this.#authenticateTeachingCenter(username, password, settings, true, true);
      }
      await this.#completeTeachingCenterCallback(callbackUrl, webVpn);
      const parsed = await this.#fetchTimetable(settings, webVpn);
      this.activeWebVpn = webVpn;
      return { status: 'SUCCESS', plan: parsed.plan, semesterLabels: parsed.semesterLabels, usedWebVpn: webVpn };
    } catch (err) {
      if (err instanceof BitSyncException) return { status: 'FAILED', reason: err.reason, message: err.message };
      return { status: 'FAILED', reason: 'NETWORK', message: '完成学校认证跳转失败，请重试' };
    }
  }

  async #completeWebVpnCallback(callbackUrl) {
    const resolved = new URL(callbackUrl, BitEndpoints.WEBVPN_ORIGIN).toString();
    await this.#followBitRedirects(resolved, false);
    if (!this.transport.hasValidCookie('webvpn.bit.edu.cn', WEBVPN_TICKET_COOKIES)) {
      throw new BitSyncException('PROTOCOL', '学校 WebVPN 会话建立失败');
    }
  }

  async #authenticateTeachingCenter(username, password, settings, webVpn, allowInteractiveChallenge) {
    const routedEntry = new URL(BitWebVpnUrl.route(BitEndpoints.jxzxAuthEntry(), webVpn));
    const preflight = await this.transport.get(routedEntry, HTML_HEADERS, false);
    if (!preflight.isRedirect) {
      throw new BitSyncException('NETWORK', `教学中心未返回认证跳转（HTTP ${preflight.status}）`);
    }
    const location = preflight.resolvedLocation();
    if (!location) {
      throw new BitSyncException('PROTOCOL', '教学中心认证跳转缺少 Location');
    }

    const serviceParam = location.searchParams.get('service');
    if (serviceParam) {
      if (!BitEndpoints.allowed(serviceParam)) {
        throw new BitSyncException('ACCESS_DENIED', '教学中心返回了非预期认证服务地址');
      }
      const auth = await this.sso.startPasswordLogin(username, password, serviceParam, allowInteractiveChallenge);
      if (auth.status === 'AUTHENTICATED') {
        await this.#completeTeachingCenterCallback(auth.callbackUrl, webVpn);
      } else if (auth.status === 'CAPTCHA') {
        return {
          status: 'CAPTCHA',
          pending: { phase: 'TEACHING_CENTER', webVpn, username, password, settings, challenge: auth.challenge },
        };
      } else if (auth.status === 'SMS') {
        return {
          status: 'SMS',
          pending: { phase: 'TEACHING_CENTER', webVpn, username, password, settings, challenge: auth.challenge },
        };
      } else {
        return auth;
      }
    } else {
      await this.#followBitRedirects(location.toString(), webVpn);
    }

    const parsed = await this.#fetchTimetable(settings, webVpn);
    this.activeWebVpn = webVpn;
    return { status: 'SUCCESS', plan: parsed.plan, semesterLabels: parsed.semesterLabels, usedWebVpn: webVpn };
  }

  async #completeTeachingCenterCallback(callbackUrl, webVpn) {
    await this.#followBitRedirects(callbackUrl, webVpn);
    const landing = new URL(BitWebVpnUrl.route(BitEndpoints.TIMETABLE_LANDING, webVpn));
    const page = await this.transport.get(landing, HTML_HEADERS, true);
    if (page.status < 200 || page.status > 299 || this.#isAuthBounce(page)) {
      throw new BitSyncException('ACCESS_DENIED', '教学中心未进入课表应用');
    }
    if (!page.url.pathname.includes('/jwapp/sys/wdkbby')) {
      throw new BitSyncException('PROTOCOL', '教学中心未跳转到课表模块');
    }
  }

  async #fetchTimetable(settings, webVpn) {
    const base = BitWebVpnUrl.route(BitEndpoints.JXZX_APP_ORIGIN, webVpn).replace(/\/+$/, '');
    await this.#prepareWdkbby(base);
    const expectedTerm = `${settings.academicYear}-${settings.academicYear + 1}-${settings.term}`;
    const firstMonday = await this.#fetchFirstMonday(base, expectedTerm, settings.academicYear);
    const coursesResp = await this.transport.postForm(
      new URL(base + BitEndpoints.TIMETABLE_COURSES),
      { XNXQDM: expectedTerm },
      AJAX_HEADERS,
      false
    );
    this.#validateJsonResponse(coursesResp);
    const previous = BitAcademicCalendar.buildSemester(settings.academicYear, settings.term, settings.weekOneMonday);
    const official = { ...previous, weekOneMonday: firstMonday };
    let parsed;
    try {
      parsed = BitJsonCourseParser.parse(coursesResp.text(), official, expectedTerm);
    } catch (err) {
      throw new BitSyncException('PROTOCOL', err.message || '教学中心课表解析失败');
    }
    if (official.weekOneMonday !== previous.weekOneMonday) {
      parsed = { ...parsed, plan: { ...parsed.plan, calendarBeforeSync: previous } };
    }
    return parsed;
  }

  async #fetchFirstMonday(base, term, academicYear) {
    const query = JSON.stringify({ XNXQDM: term, ZC: '1' });
    const response = await this.transport.postForm(
      new URL(base + BitEndpoints.TIMETABLE_FIRST_DAY),
      { requestParamStr: query },
      AJAX_HEADERS,
      false
    );
    this.#validateJsonResponse(response);
    let data;
    try {
      data = JSON.parse(response.text())?.data;
    } catch {
      data = null;
    }
    const mondays = Array.isArray(data) ? data.filter((item) => String(item?.XQ) === '1') : [];
    const dateStr = mondays.length === 1 ? String(mondays[0]?.RQ || '').trim() : '';
    const parts = parseDateParts(dateStr);
    if (!parts || dayOfWeekIso(dateStr) !== 1 || parts.year < academicYear || parts.year > academicYear + 1) {
      throw new BitSyncException('PROTOCOL', '教务系统未返回有效的第 1 周周一日期');
    }
    return dateStr;
  }

  async #prepareWdkbby(base) {
    for (const path of [
      '/jwapp/sys/wdkbby/*default/index.do',
      BitEndpoints.TIMETABLE_APP_CONFIG,
      BitEndpoints.TIMETABLE_I18N,
    ]) {
      const resp = await this.transport.get(new URL(base + path), HTML_HEADERS, true);
      if (resp.status < 200 || resp.status > 299 || this.#isAuthBounce(resp)) {
        throw new BitSyncException('ACCESS_DENIED', '教学中心会话无效或已过期');
      }
    }
  }

  #validateJsonResponse(response) {
    if (response.isRedirect || this.#isAuthBounce(response)) {
      throw new BitSyncException('ACCESS_DENIED', '教学中心会话已失效，请重新登录');
    }
    if (response.status < 200 || response.status > 299) {
      throw new BitSyncException('NETWORK', `教学中心课表接口返回异常（HTTP ${response.status}）`);
    }
    const text = response.text().trimStart();
    if (!text.startsWith('{')) {
      throw new BitSyncException('PROTOCOL', '教学中心未返回 JSON 课表数据');
    }
    let obj;
    try {
      obj = JSON.parse(text);
    } catch {
      throw new BitSyncException('PROTOCOL', '教学中心 JSON 解析失败');
    }
    const code = obj.code !== undefined && obj.code !== null ? String(obj.code) : '0';
    if (code && code !== '0') {
      throw new BitSyncException('PROTOCOL', `教学中心拒绝了课表查询（code=${code}）`);
    }
  }

  async #followBitRedirects(startUrl, webVpn) {
    let current = BitWebVpnUrl.route(startUrl, webVpn);
    for (let i = 0; i < 12; i++) {
      let uri;
      try {
        uri = new URL(current);
      } catch {
        throw new BitSyncException('PROTOCOL', '学校认证返回了无效地址');
      }
      if (!BitEndpoints.allowed(uri)) {
        throw new BitSyncException('ACCESS_DENIED', '已拦截非北理工域名的认证跳转');
      }
      const response = await this.transport.get(uri, HTML_HEADERS, false);
      if (!response.isRedirect) return response;
      const next = response.resolvedLocation();
      if (!next) throw new BitSyncException('PROTOCOL', '学校认证跳转缺少目标地址');
      current = BitWebVpnUrl.route(next.toString(), webVpn);
    }
    throw new BitSyncException('PROTOCOL', '学校认证跳转次数过多');
  }

  #isAuthBounce(response) {
    const host = response.url.hostname.toLowerCase();
    const path = response.url.pathname;
    return host === 'sso.bit.edu.cn' || path.includes('/cas/login') || path.includes('/auth-protocol-core/login');
  }
}
