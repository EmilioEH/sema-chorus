// Opens a static web app in real Chrome.
//   node web_check.mjs <folder>                  smoke test
//   node web_check.mjs <folder> <scenario.mjs>   scoring tests
// Prints one JSON line.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { chromium } from 'playwright-core';

const root = path.resolve(process.argv[2]);
const scenario = process.argv[3];
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.webmanifest': 'application/manifest+json', '.svg': 'image/svg+xml', '.png': 'image/png' };

const server = http.createServer((req, res) => {
  const rel = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  const file = path.join(root, rel.endsWith('/') ? rel + 'index.html' : rel);
  if (!file.startsWith(root + path.sep) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) {
    res.writeHead(rel === '/favicon.ico' ? 204 : 404); res.end(); return;
  }
  res.writeHead(200, { 'content-type': TYPES[path.extname(file)] || 'application/octet-stream', 'cache-control': 'no-store' });
  res.end(fs.readFileSync(file));
});
await new Promise(r => server.listen(0, '127.0.0.1', r));
const url = `http://127.0.0.1:${server.address().port}/`;

const browser = await chromium.launch(process.env.CHROME_PATH
  ? { executablePath: process.env.CHROME_PATH, args: ['--no-sandbox', '--headless=shell'] }
  : { channel: 'chrome' });

async function open({ clock = false } = {}) {
  const context = await browser.newContext({ viewport: { width: 420, height: 860 }, permissions: [] });
  const page = await context.newPage();
  const problems = [];
  const add = p => { if (!problems.includes(p)) problems.push(p); };
  page.setDefaultTimeout(4000);
  page.on('pageerror', e => add(`error in the code: ${e.message}`));
  page.on('console', m => { if (m.type() === 'error' && !/Failed to load resource/.test(m.text())) add(`console error: ${m.text()}`); });
  page.on('response', r => { if (r.status() === 404) add(`missing file: ${new URL(r.url()).pathname}`); });
  await page.route(u => u.hostname !== '127.0.0.1', r => { add(`it asked for something online: ${r.request().url().slice(0, 120)}`); r.abort(); });
  if (clock) await page.clock.install({ time: new Date('2026-03-04T10:00:00') });
  page.on('dialog', d => d.accept());
  await page.goto(url, { waitUntil: 'load' });
  return { context, page, problems, url };
}

let out;
if (!scenario) {
  const { page, problems } = await open();
  await page.waitForTimeout(400);
  const empty = !(await page.evaluate(() => document.body && document.body.innerText.trim() + document.querySelectorAll('button,input,canvas,svg').length));
  if (empty || (await page.evaluate(() => document.body.children.length)) === 0) problems.push('the page is empty');
  out = { ok: problems.length === 0, problems };
} else {
  const tests = (await import(pathToFileURL(path.resolve(scenario)).href)).default;
  const results = [];
  for (const t of tests) {
    const s = await open({ clock: !!t.clock });
    try {
      await Promise.race([t.run(s), new Promise((_, no) => setTimeout(() => no(new Error('took too long')), 20000))]);
      results.push({ name: t.name, ok: true, error: '' });
    } catch (e) {
      results.push({ name: t.name, ok: false, error: String(e.message || e).split('\n')[0].slice(0, 300) });
    }
    await s.context.close().catch(() => {});
  }
  out = { results };
}
console.log(JSON.stringify(out));
await browser.close();
server.close();
