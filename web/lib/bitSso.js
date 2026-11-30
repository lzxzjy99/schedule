import { BitSsoCrypto } from './bitCrypto.js';
import { BitEndpoints, HTML_HEADERS, USER_AGENT } from './bitHttp.js';

function unescapeHtml(raw) {
  return String(raw || '')
    .replaceAll('&amp;', '&')
    .replaceAll('&lt;', '<')
    .replaceAll('&gt;', '>')
    .replaceAll('&quot;', '"')
    .replaceAll('&#39;', "'");
}

export const BitSsoHtmlParser = {
  elementText(html, id) {
    const escaped = id.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const tagRe = new RegExp(`<([a-zA-Z0-9]+)\\b[^>]*\\bid\\s*=\\s*["']${escaped}["'][^>]*>([\\s\\S]*?)<\\/\\1\\s*>`, 'i');
    const tagMatch = tagRe.exec(html);
    if (tagMatch) {
      const plain = tagMatch[2].replace(/<[^>]+>/g, '').trim();
      if (plain) return unescapeHtml(plain);
    }
    const inputRe = new RegExp(`<input\\b[^>]*\\bid\\s*=\\s*["']${escaped}["'][^>]*\\bvalue\\s*=\\s*["']([^"']*)["'][^>]*>`, 'i');
    const inputMatch = inputRe.exec(html);
    if (inputMatch) {
      const val = inputMatch[1].trim();
      if (val) return unescapeHtml(val);
    }
    return '';
  },

  resolveAction(responseUrl, html) {
    const formMatch = /<form\b[^>]*\baction\s*=\s*["']([^"']+)["']/i.exec(html);
    const action = formMatch && formMatch[1].trim() ? formMatch[1].trim() : 'login';
    return new URL(unescapeHtml(action), responseUrl);
  },

  parseLoginPage(html, responseUrl) {
    const execution = this.elementText(html, 'login-page-flowkey');
    const cryptoKey = this.elementText(html, 'login-croypto');
    const errorMsg = this.elementText(html, 'login-error-msg');
    const errorCode = this.elementText(html, 'login-error-code');
    const page =
      execution && cryptoKey
        ? {
            execution,
            cryptoKey,
            formAction: this.resolveAction(responseUrl, html),
            riskSystem: this.elementText(html, 'riskSystemSwitch'),
            targetSystem: this.elementText(html, 'targetSystem'),
            siteId: this.elementText(html, 'siteId'),
          }
        : null;
    return { page, errorMsg, errorCode };
  },

  parseSecondFactorPage(html, responseUrl) {
    const execution = this.elementText(html, 'login-page-flowkey');
    const userObjectId = this.elementText(html, 'user-object-id');
    const hasMarker =
      html.includes('secondSmsLoginForm') || html.includes('second-auth-tip') || html.includes('cas-gateway');
    if (!execution || !userObjectId || !hasMarker) return null;
    return {
      execution,
      formAction: this.resolveAction(responseUrl, html),
      userObjectId,
      phone: this.elementText(html, 'phone-number'),
    };
  },
};

export function sniffImageMime(bytes, contentType = '') {
  const ct = contentType.split(';')[0].trim();
  if (ct.startsWith('image/')) return ct;
  if (bytes && bytes.length >= 4) {
    if (bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) return 'image/png';
    if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return 'image/jpeg';
    if (bytes[0] === 0x47 && bytes[1] === 0x49 && bytes[2] === 0x46) return 'image/gif';
  }
  return 'image/png';
}

export class BitSsoClient {
  constructor(transport, ssoOrigin = BitEndpoints.SSO_ORIGIN, nowMillis = () => Date.now()) {
    this.transport = transport;
    this.ssoOrigin = ssoOrigin;
    this.casBase = `${ssoOrigin}/cas`;
    this.nowMillis = nowMillis;
  }

  async startPasswordLogin(username, password, serviceUrl, allowInteractiveChallenge = true) {
    const cleanUser = String(username || '').trim();
    if (!cleanUser || !password) {
      return { status: 'FAILED', reason: 'INVALID_CREDENTIALS', message: '请输入账号和密码' };
    }
    const loginUri = new URL(`${this.casBase}/login?service=${BitEndpoints.urlEncode(serviceUrl)}`);
    let loaded;
    try {
      loaded = await this.transport.get(loginUri, HTML_HEADERS, false);
    } catch {
      return { status: 'FAILED', reason: 'NETWORK', message: '无法连接学校统一身份认证服务' };
    }

    const existing = this.#extractTicketCallback(loaded, serviceUrl);
    if (existing) return { status: 'AUTHENTICATED', callbackUrl: existing.callback, ticket: existing.ticket };
    if (loaded.status < 200 || loaded.status > 299) {
      return { status: 'FAILED', reason: 'NETWORK', message: `学校统一身份认证暂时不可用（HTTP ${loaded.status}）` };
    }

    const html = loaded.text();
    const { page } = BitSsoHtmlParser.parseLoginPage(html, loaded.url);
    if (!page) {
      return { status: 'FAILED', reason: 'PROTOCOL', message: '未能解析学校登录页面参数' };
    }
    const referer = loaded.url.toString();

    const captcha = await this.#checkCaptcha(cleanUser, referer);
    if (captcha) {
      if (!allowInteractiveChallenge) {
        return { status: 'FAILED', reason: 'CAPTCHA_INVALID', message: '学校要求输入图形验证码' };
      }
      return {
        status: 'CAPTCHA',
        challenge: {
          username: cleanUser,
          password,
          serviceUrl,
          page,
          referer,
          imageDataUrl: captcha.imageDataUrl,
          captchaPayloadJson: captcha.payloadJson,
        },
      };
    }

    return this.#submitPasswordForm(cleanUser, password, serviceUrl, page, referer, '', '{}', allowInteractiveChallenge);
  }

  async refreshCaptcha(challenge) {
    const refreshed = await this.#checkCaptcha(challenge.username, challenge.referer);
    if (!refreshed) return null;
    return { ...challenge, imageDataUrl: refreshed.imageDataUrl, captchaPayloadJson: refreshed.payloadJson };
  }

  async submitCaptcha(challenge, captchaCode) {
    const code = String(captchaCode || '').trim();
    if (!code) {
      return { status: 'FAILED', reason: 'CAPTCHA_INVALID', message: '请输入图形验证码' };
    }
    return this.#submitPasswordForm(
      challenge.username,
      challenge.password,
      challenge.serviceUrl,
      challenge.page,
      challenge.referer,
      code,
      challenge.captchaPayloadJson,
      true
    );
  }

  async submitSmsCode(challenge, smsCode, trustDevice = true) {
    const code = String(smsCode || '').trim();
    if (!code) {
      return { status: 'FAILED', reason: 'SMS_INVALID', message: '请输入短信验证码' };
    }
    try {
      const checkUri = new URL(`${this.casBase}/api/protected/sms/checkToken`);
      const checkBody = JSON.stringify({
        phone: challenge.opaquePhone,
        token: code,
        delete: false,
        trustDevice: Boolean(trustDevice),
      });
      const checkResp = await this.transport.postRaw(
        checkUri,
        checkBody,
        'application/json; charset=UTF-8',
        this.#protectedHeaders(`${this.casBase}/`, true)
      );
      let checkJson = null;
      try {
        checkJson = JSON.parse(checkResp.text());
      } catch {
        checkJson = null;
      }
      if (checkResp.status < 200 || checkResp.status > 299 || checkJson?.code !== 200) {
        const msg = this.#extractApiMessage(checkJson) || '短信验证码错误或已失效';
        return { status: 'FAILED', reason: 'SMS_INVALID', message: msg };
      }

      const form = {
        username: challenge.username,
        password: code,
        type: 'smsLogin',
        _eventId: 'submit',
        geolocation: '',
        execution: challenge.page.execution,
        captcha_code: '',
        trustDevice: String(Boolean(trustDevice)),
      };
      const postResp = await this.transport.postForm(
        challenge.page.formAction,
        form,
        { Referer: `${this.casBase}/`, Origin: this.ssoOrigin },
        false
      );
      return this.#evaluateLoginResponse(postResp, challenge.username, challenge.serviceUrl, false, '短信验证码错误或已失效');
    } catch {
      return { status: 'FAILED', reason: 'NETWORK', message: '提交短信验证码时网络异常' };
    }
  }

  async #submitPasswordForm(username, password, serviceUrl, page, referer, captchaCode, captchaPayloadJson, allowInteractiveChallenge) {
    try {
      const form = {
        type: 'UsernamePassword',
        _eventId: 'submit',
        geolocation: '',
        execution: page.execution,
        username,
        croypto: page.cryptoKey,
        captcha_code: captchaCode,
        password: BitSsoCrypto.encryptAesBase64(password, page.cryptoKey),
        captcha_payload: BitSsoCrypto.encryptAesBase64(captchaPayloadJson, page.cryptoKey),
      };
      if (page.riskSystem.toUpperCase() === 'USTC') {
        const riskJson = await this.#fetchUstcRiskPayload(referer);
        form.risk_payload = BitSsoCrypto.encryptAesBase64(JSON.stringify(riskJson), page.cryptoKey);
        form.targetSystem = page.targetSystem || 'sso';
        form.siteId = page.siteId || 'sourceId';
        form.riskEngine = 'true';
      }
      const response = await this.transport.postForm(
        page.formAction,
        form,
        { Referer: referer, Origin: this.ssoOrigin },
        false
      );
      return this.#evaluateLoginResponse(response, username, serviceUrl, allowInteractiveChallenge, '用户名或密码错误');
    } catch {
      return { status: 'FAILED', reason: 'NETWORK', message: '统一身份认证请求失败，请检查网络' };
    }
  }

  async #evaluateLoginResponse(response, username, serviceUrl, allowInteractiveChallenge, defaultReject) {
    const ticketMatch = this.#extractTicketCallback(response, serviceUrl);
    if (ticketMatch) {
      return { status: 'AUTHENTICATED', callbackUrl: ticketMatch.callback, ticket: ticketMatch.ticket };
    }
    const body = response.text();
    const secondFactor = BitSsoHtmlParser.parseSecondFactorPage(body, response.url);
    if (secondFactor) {
      if (!allowInteractiveChallenge) {
        return { status: 'FAILED', reason: 'SMS_INVALID', message: '学校要求短信二次验证' };
      }
      return this.#triggerSecondFactorSms(username, serviceUrl, secondFactor);
    }

    const { page: returnedPage, errorMsg, errorCode } = BitSsoHtmlParser.parseLoginPage(body, response.url);
    const isLoginPath = response.url.pathname.replace(/\/+$/, '').endsWith('/cas/login');
    const rejected = [400, 401, 403].includes(response.status) && isLoginPath;
    const loginMarkup =
      returnedPage !== null ||
      (isLoginPath && ['login-page-flowkey', 'normalLoginForm', 'cas-gateway'].some((m) => body.includes(m)));
    if (rejected || loginMarkup) {
      const detail = errorMsg || defaultReject;
      const reason = detail.includes('验证码') || errorCode.toUpperCase().includes('CAPTCHA')
        ? 'CAPTCHA_INVALID'
        : 'INVALID_CREDENTIALS';
      return { status: 'FAILED', reason, message: detail };
    }
    if (response.status >= 400 && response.status <= 599) {
      return { status: 'FAILED', reason: 'NETWORK', message: `学校认证服务异常（HTTP ${response.status}）` };
    }
    return { status: 'FAILED', reason: 'PROTOCOL', message: '学校未返回有效的认证票据' };
  }

  async #triggerSecondFactorSms(username, serviceUrl, page) {
    let phoneLookup = null;
    try {
      const encrypted = BitSsoCrypto.encryptGatewayBody({ userId: page.userObjectId });
      const resp = await this.transport.postRaw(
        new URL(`${this.casBase}/api/protected/sms/getPhoneNumberByUserId`),
        encrypted.body,
        'application/json; charset=UTF-8',
        {
          ...this.#protectedHeaders(`${this.casBase}/`, true),
          hasCrypto: 'true',
          privateKey: encrypted.encryptedKey,
        }
      );
      if (resp.status >= 200 && resp.status <= 299 && resp.text().trim()) {
        phoneLookup = BitSsoCrypto.decryptGatewayResponse(resp.text(), encrypted.aesKey)?.data || null;
      }
    } catch {
      phoneLookup = null;
    }

    const opaquePhone = (phoneLookup?.tel || '').trim() || page.phone;
    if (!opaquePhone) {
      return { status: 'FAILED', reason: 'PROTOCOL', message: '未能获取二次验证绑定手机号' };
    }
    const maskedPhone = (phoneLookup?.maskTel || '').trim() || '绑定手机';

    let sendResp;
    try {
      sendResp = await this.transport.postRaw(
        new URL(`${this.casBase}/api/protected/sms/publicNoToken/sendSmsCode`),
        JSON.stringify({ phone: opaquePhone, businessNo: '0008' }),
        'application/json; charset=UTF-8',
        this.#protectedHeaders(`${this.casBase}/`, true)
      );
    } catch {
      return { status: 'FAILED', reason: 'NETWORK', message: '发送短信验证码失败' };
    }

    let sendJson = null;
    try {
      sendJson = JSON.parse(sendResp.text());
    } catch {
      sendJson = null;
    }
    const sendCode = sendJson?.code ?? -1;
    const sendMsg = this.#extractApiMessage(sendJson);
    const alreadySent = sendMsg.includes('验证码') && sendMsg.includes('有效期内') && sendMsg.includes('重复发送');
    if (sendResp.status < 200 || sendResp.status > 299 || (sendCode !== 200 && !alreadySent)) {
      return { status: 'FAILED', reason: 'SMS_INVALID', message: sendMsg || '发送短信验证码失败' };
    }

    return {
      status: 'SMS',
      challenge: {
        username,
        serviceUrl,
        page,
        opaquePhone,
        maskedPhone,
      },
    };
  }

  async #checkCaptcha(username, referer) {
    const encodedUser = BitEndpoints.urlEncode(username);
    const uri = new URL(`${this.casBase}/api/protected/user/findCaptchaCount/${encodedUser}?${this.nowMillis()}`);
    let response;
    try {
      response = await this.transport.get(uri, this.#protectedHeaders(referer, false));
    } catch {
      return null;
    }
    if (response.status < 200 || response.status > 299) return null;
    let data = null;
    try {
      data = JSON.parse(response.text())?.data || null;
    } catch {
      return null;
    }
    if (!data) return null;
    const inv = data.captchaInvisible;
    const required =
      inv === null || inv === undefined
        ? false
        : typeof inv === 'boolean'
          ? inv
          : typeof inv === 'number'
            ? inv !== 0
            : typeof inv === 'string'
              ? inv.length > 0 && inv.toLowerCase() !== 'false' && inv !== '0'
              : true;
    if (!required) return null;
    const captchaUrl = String(data.captchaUrl || '');
    if (!captchaUrl) return null;
    const imageDataUrl = await this.#fetchCaptchaDataUrl(captchaUrl, referer);
    if (!imageDataUrl) return null;
    const payloadJson = data.captchaPayload ? JSON.stringify(data.captchaPayload) : '{}';
    return { imageDataUrl, payloadJson };
  }

  async #fetchCaptchaDataUrl(rawUrl, referer) {
    if (rawUrl.startsWith('data:')) {
      return rawUrl.includes(';base64,') ? rawUrl : null;
    }
    let target;
    try {
      target = new URL(rawUrl, `${this.casBase}/`);
    } catch {
      return null;
    }
    try {
      const resp = await this.transport.get(target, { Referer: referer });
      if (resp.status >= 200 && resp.status <= 299 && resp.bytes.length > 0) {
        const mime = sniffImageMime(resp.bytes, resp.contentType);
        return `data:${mime};base64,${resp.bytes.toString('base64')}`;
      }
      return null;
    } catch {
      return null;
    }
  }

  async #fetchUstcRiskPayload(referer) {
    const host = new URL(this.ssoOrigin).hostname || 'sso.bit.edu.cn';
    let deviceCookie = this.transport.cookieValue('device', host);
    if (!deviceCookie) {
      deviceCookie = BitSsoCrypto.sha256Hex(String(this.nowMillis()));
      this.transport.setCookie('device', deviceCookie, host);
    }
    const groupId = this.transport.cookieValue('riskSystemGroupId', host) || '';
    const fp = BitSsoCrypto.buildRiskFingerprint(deviceCookie, USER_AGENT, groupId);
    try {
      const resp = await this.transport.postRaw(
        new URL(`${this.ssoOrigin}/ustc-rba-front/fp`),
        JSON.stringify(fp),
        'application/json; charset=UTF-8',
        { Referer: referer, Origin: this.ssoOrigin }
      );
      const json = JSON.parse(resp.text());
      const token = json.responsetoken || json.data?.responsetoken || '';
      return token ? { token, groupId } : { error: true };
    } catch {
      return { error: true };
    }
  }

  #protectedHeaders(referer, includeOrigin) {
    return {
      Referer: referer,
      ...(includeOrigin ? { Origin: this.ssoOrigin } : {}),
      ...BitSsoCrypto.protectedCsrfHeaders(),
    };
  }

  #extractTicketCallback(response, serviceUrl) {
    const candidates = [response.resolvedLocation(), response.url].filter(Boolean);
    for (const uri of candidates) {
      const ticket = uri.searchParams.get('ticket');
      if (ticket && ticket.trim()) {
        const loc = response.resolvedLocation();
        const callback = loc
          ? loc.toString()
          : `${serviceUrl}${serviceUrl.includes('?') ? '&' : '?'}ticket=${BitEndpoints.urlEncode(ticket)}`;
        return { callback, ticket };
      }
    }
    return null;
  }

  #extractApiMessage(json) {
    if (!json) return '';
    for (const key of ['message', 'msg', 'errorMessage']) {
      if (typeof json[key] === 'string' && json[key].trim()) return json[key].trim();
    }
    const data = json.data;
    if (data && typeof data === 'object') {
      for (const key of ['message', 'msg', 'errorMessage']) {
        if (typeof data[key] === 'string' && data[key].trim()) return data[key].trim();
      }
    }
    return '';
  }
}
