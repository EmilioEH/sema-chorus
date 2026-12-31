// Opens a web app in Chrome under the same rules as on the phone, presses its buttons and prints what happened.
// node open-page.mjs <folder> <file with the probe> <file with the rules> <pictures: name without .png> <file with the scripts that let time go by>
import { createServer } from 'node:http'
import { readFileSync, writeFileSync, existsSync, statSync, mkdtempSync } from 'node:fs'
import { join, normalize, extname } from 'node:path'
import { tmpdir } from 'node:os'
import { spawn } from 'node:child_process'

const [root, probeFile, rulesFile, picture, lifeFile] = process.argv.slice(2)
const probe = readFileSync(probeFile, 'utf8'), rules = readFileSync(rulesFile, 'utf8').trim(), life = lifeFile ? JSON.parse(readFileSync(lifeFile, 'utf8')) : null
const types = { '.html': 'text/html', '.js': 'application/javascript', '.mjs': 'application/javascript', '.css': 'text/css', '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png' }
const server = createServer((q, r) => {
  const name = normalize(decodeURIComponent(new URL(q.url, 'http://x').pathname)).replace(/^\/+/, '') || 'index.html', file = join(root, name)
  if (!file.startsWith(root) || !existsSync(file) || !statSync(file).isFile()) { r.writeHead(404).end(); return }
  r.writeHead(200, { 'Content-Type': (types[extname(file)] ?? 'application/octet-stream') + '; charset=utf-8', 'Content-Security-Policy': rules }).end(readFileSync(file))
})
await new Promise(ok => server.listen(0, '127.0.0.1', ok))
const wait = ms => new Promise(ok => setTimeout(ok, ms))

const chrome = spawn(process.env.CHROME ?? 'google-chrome', ['--headless=new', '--remote-debugging-port=0', '--no-first-run', '--no-sandbox', '--user-data-dir=' + mkdtempSync(join(tmpdir(), 'page-')), 'about:blank'])
const socket = await new Promise((ok, no) => { let all = ''; chrome.stderr.on('data', d => { all += d; const m = all.match(/DevTools listening on (ws:\S+)/); if (m) ok(m[1]) }); chrome.on('exit', () => no(new Error(all))); setTimeout(() => no(new Error('Chrome is slow: ' + all)), 30000) })
const ws = new WebSocket(socket); await new Promise(ok => { ws.onopen = ok })
let id = 0; const open = new Map(), errors = []; let loaded = false
const line = (at, n, text) => `${(at ?? '').split('/').pop().split('?')[0] || 'index.html'}, line ${n}: ${text.slice(0, 300)}`
ws.onmessage = m => {
  const { id, result, error, method, params: p } = JSON.parse(m.data)
  if (id) { open.get(id)?.(error ? { error } : result); open.delete(id); return }
  if (method === 'Page.loadEventFired') loaded = true
  if (method === 'Page.javascriptDialogOpening') send('Page.handleJavaScriptDialog', { accept: true, promptText: 'Test' })
  if (method === 'Runtime.exceptionThrown') { const d = p.exceptionDetails; errors.push(line(d.url, d.lineNumber + 1, 'Uncaught ' + (d.exception?.description?.split('\n')[0] ?? d.text))) }
  if (method === 'Runtime.consoleAPICalled' && p.type === 'error') errors.push(line(p.stackTrace?.callFrames[0]?.url, (p.stackTrace?.callFrames[0]?.lineNumber ?? 0) + 1, p.args.map(a => a.value ?? a.description ?? '').join(' ')))
  if (method === 'Log.entryAdded' && p.entry.level === 'error' && !/favicon/.test(p.entry.url + p.entry.text)) errors.push(line(p.entry.url, p.entry.lineNumber ?? 0, p.entry.text))
}
let session
const send = (method, params = {}) => Promise.race([new Promise(ok => { open.set(++id, ok); ws.send(JSON.stringify({ id, method, params, sessionId: session })) }), wait(8000).then(() => null)])
const done = async report => { console.log(JSON.stringify({ errors, ...report })); chrome.kill(); server.close(); process.exit(0) }
const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
session = (await send('Target.attachToTarget', { targetId, flatten: true })).sessionId
const size = (width, height) => send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 2, mobile: true })
const shot = async name => { const s = await send('Page.captureScreenshot', { format: 'png' }); if (picture && s?.data) writeFileSync(`${picture}${name}.png`, Buffer.from(s.data, 'base64')) }
for (const x of ['Page', 'Runtime', 'Log']) await send(x + '.enable')
await size(380, 800)
if (life) await send('Page.addScriptToEvaluateOnNewDocument', { source: life.clock })
await send('Page.navigate', { url: `http://127.0.0.1:${server.address().port}/` })
for (let i = 0; i < 160 && !loaded; i++) await wait(50)
if (!loaded) await done({ froze: true })
await wait(900); await shot('')
if (!await send('Runtime.evaluate', { expression: probe })) await done({ froze: true })
let last = {}, finished = false
for (let i = 0; i < 130; i++) {
  await wait(150)
  const said = await send('Runtime.evaluate', { expression: 'JSON.stringify(window.__sema||null)' })
  if (!said) await done({ ...last, froze: true })
  const now = JSON.parse(said.result?.value ?? 'null'); if (!now) break
  const { done: over, ...rest } = now; last = rest; if (over) { finished = true; break }
}
await wait(200); await shot('-used')
const text = await send('Runtime.evaluate', { expression: 'document.body.innerText' }); if (picture) writeFileSync(`${picture}-text.txt`, String(text?.result?.value ?? ''))
await size(800, 760); await wait(300); await shot('-open')
if (life && finished) { // once more from the start, and then time goes by
  await size(380, 800)
  const run = async expression => (await send('Runtime.evaluate', { expression }))?.result?.value, tell = () => run(life.tell)
  const open = async ms => { await run(`window.__jump&&__jump(${ms})`); loaded = false; await send('Page.reload'); for (let i = 0; i < 160 && !loaded; i++) await wait(50); await wait(900); return tell() }
  await run('localStorage.clear()'); const moments = [await open(0)]
  await run(life.use); for (let i = 0; i < 40 && !await run('!!(window.__used&&__used.done)'); i++) await wait(150)
  if (life.looks) last.looks = JSON.parse(await run(life.looks) ?? '[]')
  moments.push(await tell()); await shot('-life'); await wait(life.watched * 1000); moments.push(await tell()); moments.push(await open(life.away * 1000)); await wait(life.watched * 1000); const later = await tell(); moments.push(await open(86400000)); moments.push(later); await shot('-next-day')
  if (moments.every(m => typeof m === 'string')) last.moments = moments
  { last.quiet ??= []; await run(life.again.replace('NAMES', JSON.stringify(last.quiet))); await wait(300 * last.quiet.length + 700); const woke = await run('window.__again?__again.changed.join("\\n"):""'); last.quiet = last.quiet.filter(q => !(woke ?? '').split('\n').includes(q)) }
  if (life.order) { await run('localStorage.clear()'); await open(0); await run(life.order); for (let i = 0; i < 20 && !await run('!!(window.__order&&__order.done)'); i++) await wait(100); const o = JSON.parse(await run('JSON.stringify(window.__order||null)') ?? 'null'); if (o) { last.order = o.order; last.dated = o.dated; last.twice = o.twice }; await shot('-order') }
}
await done(last)
