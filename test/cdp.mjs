// WebView ichidagi sahifada JS bajarish (faqat debug APK, emulyator testi uchun)
const mode = process.argv[2] || 'check';
const targets = await (await fetch('http://127.0.0.1:9222/json')).json();
const page = targets.find(t => t.type === 'page' && /lahzam/.test(t.url)) || targets.find(t => t.type === 'page');
if (!page) { console.log(JSON.stringify({ error: 'no page', targets })); process.exit(0); }
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((ok, no) => { ws.onopen = ok; ws.onerror = no; });
let n = 0; const wait = new Map();
ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id && wait.has(m.id)) { wait.get(m.id)(m); wait.delete(m.id); } };
const ev = (expression) => new Promise(ok => { const id = ++n; wait.set(id, ok); ws.send(JSON.stringify({ id, method: 'Runtime.evaluate', params: { expression, awaitPromise: true, returnByValue: true } })); });
const exprs = {
  check: `(async () => ({
    url: location.href, title: document.title, ua: navigator.userAgent,
    app: window.LAHZAM_APP || null, bridge: typeof window.LahzamAndroid,
    standalone: matchMedia('(display-mode: standalone)').matches,
    andGate: !!document.getElementById('and-gate'), vpn: !!document.getElementById('vpnblock'),
    share: typeof navigator.share, mediaDevices: !!navigator.mediaDevices,
    recorder: typeof MediaRecorder !== 'undefined' && MediaRecorder.isTypeSupported ? ['audio/webm','audio/webm;codecs=opus','audio/mp4','video/webm','video/mp4'].filter(t => MediaRecorder.isTypeSupported(t)) : null,
    body: (document.body && document.body.innerText || '').slice(0, 300)
  }))()`,
  video: `navigator.mediaDevices.getUserMedia({ video: true }).then(s => { const r = { ok: true, tracks: s.getTracks().map(t => t.kind + ':' + t.label) }; s.getTracks().forEach(t => t.stop()); return r; }, e => ({ ok: false, name: e.name, msg: e.message }))`,
  audio: `navigator.mediaDevices.getUserMedia({ audio: true }).then(s => { const r = { ok: true, tracks: s.getTracks().map(t => t.kind + ':' + t.label) }; s.getTracks().forEach(t => t.stop()); return r; }, e => ({ ok: false, name: e.name, msg: e.message }))`,
  front: `navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user' } }).then(s => { const r = { ok: true, tracks: s.getTracks().map(t => t.label) }; s.getTracks().forEach(t => t.stop()); return r; }, e => ({ ok: false, name: e.name, msg: e.message }))`,
  devices: `navigator.mediaDevices.enumerateDevices().then(d => d.map(x => x.kind + ':' + x.label))`,
  google: `(() => { const a = [...document.querySelectorAll('a,button')].find(x => /Google bilan/.test(x.textContent)); if (!a) return { found: false }; const h = a.getAttribute('href'); a.click(); return { found: true, href: h ? h.slice(0, 80) : null }; })()`,
  page: `({ url: location.href.slice(0, 120), body: (document.body && document.body.innerText || '').slice(0, 400) })`,
  save: `(async () => { const c = document.createElement('canvas'); c.width = 64; c.height = 64; const g = c.getContext('2d'); g.fillStyle = '#FF5A1F'; g.fillRect(0,0,64,64); const b = await new Promise(r => c.toBlob(r, 'image/png')); const a = document.createElement('a'); a.href = URL.createObjectURL(b); a.download = 'lahzam-test.png'; document.body.appendChild(a); a.click(); a.remove(); return { size: b.size }; })()`
};
const r = await ev(exprs[mode] || mode);
console.log(JSON.stringify(r.result ? r.result.result.value ?? r.result : r, null, 1));
ws.close();
process.exit(0);
