const ROWS = ['Kick', 'Snare', 'Hat', 'Clap'], STEPS = 8, $ = id => document.getElementById(id);
const empty = () => ROWS.map(() => Array(STEPS).fill(false));
let state = { patterns: { A: empty(), B: empty(), C: empty(), D: empty() }, tempo: 120, chosen: 'A', mutes: [false, false, false, false] };
try { state = { ...state, ...JSON.parse(localStorage.getItem('step-beat')) }; } catch {}
let step = -1, timer = null, clip = null;
const length = () => 30000 / state.tempo, cells = () => state.patterns[state.chosen];
function render() {
  localStorage.setItem('step-beat', JSON.stringify(state));
  $('tempo').value = state.tempo; $('tempo-value').textContent = state.tempo; $('paste').disabled = !clip;
  for (const b of document.querySelectorAll('.pattern')) b.classList.toggle('on', b.dataset.pattern === state.chosen);
  $('grid').innerHTML = '';
  ROWS.forEach((name, r) => {
    const row = document.createElement('div'), mute = document.createElement('button'); row.className = 'row';
    mute.className = 'mute'; mute.dataset.row = r; mute.textContent = name; mute.classList.toggle('on', state.mutes[r]);
    mute.onclick = () => { state.mutes[r] = !state.mutes[r]; render(); }; row.append(mute);
    for (let s = 0; s < STEPS; s++) {
      const c = document.createElement('button'); c.className = 'cell'; c.dataset.row = r; c.dataset.step = s;
      c.classList.toggle('on', cells()[r][s]); c.classList.toggle('now', s === step);
      c.onclick = () => { cells()[r][s] = !cells()[r][s]; render(); }; row.append(c);
    }
    $('grid').append(row);
  });
}
function tick() { step = (step + 1) % STEPS; ROWS.forEach((_, r) => { if (cells()[r][step] && !state.mutes[r]) playSound(r); }); render(); }
$('play').onclick = () => { if (timer) { clearInterval(timer); timer = null; step = -1; $('play').textContent = 'Play'; render(); } else { $('play').textContent = 'Stop'; tick(); timer = setInterval(tick, length()); } };
$('tempo').oninput = () => { state.tempo = +$('tempo').value; if (timer) { clearInterval(timer); timer = setInterval(tick, length()); } render(); };
for (const b of document.querySelectorAll('.pattern')) b.onclick = () => { state.chosen = b.dataset.pattern; render(); };
$('copy').onclick = () => { clip = structuredClone(cells()); render(); };
$('paste').onclick = () => { if (clip) state.patterns[state.chosen] = structuredClone(clip); render(); };
$('clear').onclick = () => { state.patterns[state.chosen] = empty(); render(); };
render();
