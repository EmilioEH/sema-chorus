const $ = id => document.getElementById(id), N = '(?:\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d+(?:\\.\\d+)?)';
const LINE = new RegExp(`^(\\s*)(${N})(?:(\\s*-\\s*)(${N}))?(?=\\D|$)(.*)$`);
const PARTS = [[0, ''], [1 / 4, '1/4'], [1 / 3, '1/3'], [1 / 2, '1/2'], [2 / 3, '2/3'], [3 / 4, '3/4'], [1, '']];
const read = s => s.trim().split(/\s+/).reduce((sum, p) => { const [a, b] = p.split('/'); return sum + (b ? a / b : +a); }, 0);
function write(x) {
  if (x <= 0) return '0';
  if (x >= 10) return String(Math.round(x));
  let whole = Math.floor(x + 1e-9); const rest = x - whole;
  let best = PARTS[0]; for (const p of PARTS) if (Math.abs(p[0] - rest) < Math.abs(best[0] - rest) - 1e-9) best = p;
  if (best[0] === 1) return String(whole + 1);
  if (!whole && best[0] === 0) return '1/4';
  return [whole || '', best[1]].filter(Boolean).join(' ');
}
function lines() {
  const from = parseFloat($('from').value), to = parseFloat($('to').value), k = from >= 1 && to >= 1 ? to / from : null;
  return $('ingredients').value.split('\n').filter(l => l.trim()).map(l => {
    const m = k && LINE.exec(l); if (!m) return l;
    const a = write(read(m[2]) * k), b = m[4] && write(read(m[4]) * k);
    return m[1] + (b && b !== a ? a + '-' + b : a) + m[5];
  });
}
function draw() {
  $('result').replaceChildren(...lines().map(t => { const li = document.createElement('li'); li.textContent = t; return li; }));
  localStorage.setItem('recipe-scaler', JSON.stringify([$('ingredients').value, $('from').value, $('to').value]));
}
try { const s = JSON.parse(localStorage.getItem('recipe-scaler')); if (s) [$('ingredients').value, $('from').value, $('to').value] = s; } catch {}
document.addEventListener('input', draw); draw();
$('copy').onclick = async () => { await navigator.clipboard.writeText(lines().join('\n')); $('status').textContent = 'Copied'; };
