import crypto from 'node:crypto';

export const GATEWAY_PUBLIC_KEY_PEM = `-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAjVr1zKwohU3xA0afprWLSQvIymaSH/V27MedFc+CecXSnORIFMAp4uEIb4taDq/2X4eMeTI66Mu/rB5GKSFDbExF2Gu4NaO/CNDpf1gHMScUrIFCh4CDqzBnx17kclvezLkIK0T8FVa4cRsINvzjbnA6jUSMaf6Fm1n9wTAtW6QYBjssGOEtCj+c38PTBdFMmJbXp3brt1tEBesz6lb3Fjp76FGvDZ08xtYG8fxYPuiMwKU04eS+mcX/BunwgpU3zwekHYB+PWRIvq0lBry9Wms25sJE5T/RAv5fEuMLbBkfcZK3+7ivSZthTmPpr2Ap/ji70ZZ6u2jvR5VJq+LJHQIDAQAB
-----END PUBLIC KEY-----`;

const ALPHANUMERIC = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789';
const VPN_KEY = Buffer.from('wrdvpnisthebest!', 'utf8');
const VPN_IV = Buffer.from('wrdvpnisthebest!', 'utf8');

function aesEcbCipherName(keyLen) {
  if (keyLen === 16) return 'aes-128-ecb';
  if (keyLen === 24) return 'aes-192-ecb';
  if (keyLen === 32) return 'aes-256-ecb';
  throw new Error('Invalid AES key size');
}

export const BitWebVpnUrl = {
  WEBVPN_ORIGIN: 'https://webvpn.bit.edu.cn',
  WEBVPN_ROUTED_HOSTS: new Set(['jxzxehall.bit.edu.cn', 'jxzxehallapp.bit.edu.cn']),

  encodeHost(host) {
    const rawBytes = Buffer.from(host, 'utf8');
    const rawLength = rawBytes.length;
    const padLength = (16 - (rawLength % 16)) % 16;
    const padded = Buffer.concat([rawBytes, Buffer.from('0'.repeat(padLength), 'utf8')]);
    const cipher = crypto.createCipheriv('aes-128-ecb', VPN_KEY, null);
    cipher.setAutoPadding(false);

    const output = Buffer.alloc(padded.length);
    let feedback = Buffer.from(VPN_IV);
    for (let offset = 0; offset < padded.length; offset += 16) {
      const keystream = cipher.update(feedback);
      const nextBlock = Buffer.alloc(16);
      for (let i = 0; i < 16; i++) {
        const encrypted = padded[offset + i] ^ keystream[i];
        nextBlock[i] = encrypted;
        output[offset + i] = encrypted;
      }
      feedback = nextBlock;
    }
    return VPN_IV.toString('hex') + output.toString('hex').slice(0, rawLength * 2);
  },

  toWebVpn(originalUrl) {
    let uri;
    try {
      uri = new URL(originalUrl);
    } catch {
      return originalUrl;
    }
    const scheme = uri.protocol.replace(':', '').toLowerCase();
    const host = uri.hostname.toLowerCase();
    if (!host || host === 'webvpn.bit.edu.cn') return originalUrl;
    const encoded = this.encodeHost(host);
    return `${this.WEBVPN_ORIGIN}/${scheme}/${encoded}${uri.pathname}${uri.search}${uri.hash}`;
  },

  route(url, webVpn) {
    if (!webVpn) return url;
    try {
      const host = new URL(url).hostname.toLowerCase();
      return this.WEBVPN_ROUTED_HOSTS.has(host) ? this.toWebVpn(url) : url;
    } catch {
      return url;
    }
  },
};

export const BitSsoCrypto = {
  encryptAesBase64(plaintext, base64Key) {
    const rawKey = Buffer.from(base64Key, 'base64');
    const algo = aesEcbCipherName(rawKey.length);
    const cipher = crypto.createCipheriv(algo, rawKey, null);
    cipher.setAutoPadding(true);
    const encrypted = Buffer.concat([cipher.update(Buffer.from(plaintext, 'utf8')), cipher.final()]);
    return encrypted.toString('base64');
  },

  protectedCsrfHeaders(randomBytesFn = crypto.randomBytes) {
    const bytes = randomBytesFn(32);
    let key = '';
    for (let i = 0; i < 32; i++) {
      key += ALPHANUMERIC[bytes[i] % ALPHANUMERIC.length];
    }
    const encoded = Buffer.from(key, 'ascii').toString('base64');
    const mid = Math.floor(encoded.length / 2);
    const mixed = encoded.slice(0, mid) + encoded + encoded.slice(mid);
    const digest = crypto.createHash('md5').update(Buffer.from(mixed, 'ascii')).digest('hex');
    return {
      'Csrf-Key': key,
      'Csrf-Value': digest,
      'Sid-Language': 'zh_CN',
    };
  },

  encryptGatewayBody(payloadObj, publicKeyPem = GATEWAY_PUBLIC_KEY_PEM) {
    const aesKey = crypto.randomBytes(16);
    const aesCipher = crypto.createCipheriv('aes-128-ecb', aesKey, null);
    aesCipher.setAutoPadding(true);
    const encryptedBody = Buffer.concat([
      aesCipher.update(Buffer.from(JSON.stringify(payloadObj), 'utf8')),
      aesCipher.final(),
    ]);

    const encryptedKey = crypto.publicEncrypt(
      { key: publicKeyPem, padding: crypto.constants.RSA_PKCS1_PADDING },
      Buffer.from(aesKey.toString('base64'), 'utf8')
    );

    return {
      body: encryptedBody.toString('base64'),
      encryptedKey: encryptedKey.toString('base64'),
      aesKey,
    };
  },

  decryptGatewayResponse(raw, aesKey) {
    const algo = aesEcbCipherName(aesKey.length);
    let current = String(raw || '').trim();
    for (let step = 0; step < 4; step++) {
      if (current.startsWith('{')) {
        try {
          return JSON.parse(current);
        } catch {
          return null;
        }
      }
      if (current.startsWith('"') && current.endsWith('"')) {
        try {
          const unwrapped = JSON.parse(current);
          if (typeof unwrapped === 'string' && unwrapped !== current) {
            current = unwrapped.trim();
            continue;
          }
        } catch {
          // try AES decrypt below
        }
      }
      try {
        const decipher = crypto.createDecipheriv(algo, aesKey, null);
        decipher.setAutoPadding(true);
        const decrypted = Buffer.concat([
          decipher.update(Buffer.from(current, 'base64')),
          decipher.final(),
        ]).toString('utf8');
        current = decrypted.trim();
      } catch {
        return null;
      }
    }
    if (current.startsWith('{')) {
      try {
        return JSON.parse(current);
      } catch {
        return null;
      }
    }
    return null;
  },

  sha256Hex(value) {
    return crypto.createHash('sha256').update(String(value), 'utf8').digest('hex');
  },

  buildRiskFingerprint(deviceCookie, userAgent, groupId = '') {
    const fonts = '["Arial","Helvetica Neue","PingFang SC","Times New Roman"]';
    const deviceMemory = '16';
    const hardwareConcurrency = '10';
    const timezone = '"Asia/Shanghai"';
    const cpuClass = '"not available"';
    const platform = '"MacIntel"';
    const language = '"zh-CN"';
    const screenResolution = '[956,1470]';
    const combined = fonts + deviceMemory + hardwareConcurrency + timezone + cpuClass + platform + language + screenResolution;
    return {
      fonts: this.sha256Hex(fonts),
      deviceMemory: this.sha256Hex(deviceMemory),
      hardwareConcurrency: this.sha256Hex(hardwareConcurrency),
      localgroupId: groupId,
      timezone,
      cpuClass: this.sha256Hex(cpuClass),
      platform,
      language,
      screenResolution,
      fingerprint: this.sha256Hex(combined),
      cookieValue: deviceCookie,
      userAgent,
      platformAuthenticator: 'support',
    };
  },
};
