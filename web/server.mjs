import fs from 'node:fs/promises';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { callDeepSeekApi, createApiHandler } from './lib/apiHandler.js';
import { BitTeachingCenterClient } from './lib/bitClient.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_DIR = path.join(__dirname, 'public');

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.wav': 'audio/wav',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
};

function readJsonBody(req, maxBytes = 64_000) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error('BODY_TOO_LARGE'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      try {
        const text = Buffer.concat(chunks).toString('utf8');
        resolve(text ? JSON.parse(text) : {});
      } catch {
        reject(new Error('INVALID_JSON'));
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, status, data) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

export function createAppServer({
  clientFactory = () => new BitTeachingCenterClient(),
  aiExtractor = callDeepSeekApi,
  stateless = false,
  sessionSecret = process.env.BIT_SESSION_SECRET || '',
} = {}) {
  const api = createApiHandler({ clientFactory, aiExtractor, stateless, sessionSecret });

  const server = http.createServer(async (req, res) => {
    try {
      const reqUrl = new URL(req.url || '/', 'http://localhost');
      const pathname = decodeURIComponent(reqUrl.pathname);

      if (pathname.startsWith('/api/')) {
        const result = await api.handle({
          method: req.method || 'GET',
          pathname,
          readJson: () => readJsonBody(req),
        });
        return sendJson(res, result.status, result.data);
      }

      if (req.method !== 'GET' && req.method !== 'HEAD') {
        res.writeHead(405);
        return res.end('Method Not Allowed');
      }

      const rel = pathname === '/' ? '/index.html' : pathname;
      const resolved = path.resolve(PUBLIC_DIR, `.${rel}`);
      if (!resolved.startsWith(PUBLIC_DIR)) {
        res.writeHead(403);
        return res.end('Forbidden');
      }

      let filePath = resolved;
      try {
        const stat = await fs.stat(filePath);
        if (stat.isDirectory()) {
          filePath = path.join(filePath, 'index.html');
          await fs.stat(filePath);
        }
      } catch {
        filePath = path.join(PUBLIC_DIR, 'index.html');
        await fs.stat(filePath);
      }

      const ext = path.extname(filePath).toLowerCase();
      const mime = MIME_TYPES[ext] || 'application/octet-stream';
      const content = await fs.readFile(filePath);
      res.writeHead(200, {
        'Content-Type': mime,
        'Content-Length': content.length,
        'Cache-Control': ['.html', '.js', '.css'].includes(ext) ? 'no-cache' : 'public, max-age=86400',
      });
      if (req.method === 'HEAD') return res.end();
      return res.end(content);
    } catch (err) {
      if (err.message === 'INVALID_JSON' || err.message === 'BODY_TOO_LARGE') {
        return sendJson(res, 400, { status: 'FAILED', reason: 'PROTOCOL', message: '请求格式无效' });
      }
      return sendJson(res, 500, { status: 'FAILED', reason: 'NETWORK', message: '服务内部异常' });
    }
  });

  server.closeAllSessions = () => api.closeAllSessions();
  return server;
}

const isMain = process.argv[1] && path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url));
if (isMain) {
  const port = Number.parseInt(process.env.PORT || '8787', 10);
  const host = process.env.HOST || '0.0.0.0';
  const server = createAppServer();
  server.listen(port, host, () => {
    console.log(`轻课·北理工网页版服务已启动: http://${host === '0.0.0.0' ? '127.0.0.1' : host}:${port}`);
    console.log('手机与电脑连接同一局域网后，可使用电脑局域网 IP 访问同一端口。');
  });
}
