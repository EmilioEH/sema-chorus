let saved = {};
try { saved = JSON.parse(localStorage.getItem('tally')) || {}; } catch {}
let count = saved.count || 0, step = saved.step || 1, past = [];
const countEl = document.getElementById('count'), undo = document.getElementById('undo');
const stepButtons = [...document.querySelectorAll('#steps button')];
function render() {
  countEl.textContent = count; undo.disabled = past.length === 0;
  for (const b of stepButtons) b.classList.toggle('on', Number(b.dataset.step) === step);
  localStorage.setItem('tally', JSON.stringify({ count, step }));
}
function set(n) { if (n !== count) { past.push(count); past = past.slice(-20); count = n; } render(); }
document.getElementById('plus').onclick = () => set(count + step);
document.getElementById('minus').onclick = () => set(Math.max(0, count - step));
document.getElementById('reset').onclick = () => set(0);
undo.onclick = () => { if (past.length) count = past.pop(); render(); };
for (const b of stepButtons) b.onclick = () => { step = Number(b.dataset.step); render(); };
render();
