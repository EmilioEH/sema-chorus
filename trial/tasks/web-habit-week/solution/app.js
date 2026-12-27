let data = load(), week = 0; const $ = id => document.getElementById(id);
function streakOf(h) { let d = new Date(), n = 0; if (!h.days.includes(key(d))) d = plus(d, -1); while (h.days.includes(key(d))) { n++; d = plus(d, -1); } return n; }
const el = (tag, cls, text) => { const e = document.createElement(tag); e.className = cls; e.textContent = text; return e; };
function draw() {
  save(data); const today = key(new Date()), start = plus(monday(new Date()), week * 7), days = [...Array(7)].map((_, i) => plus(start, i));
  $('week-label').textContent = `${short(days[0])} - ${short(days[6])}`; $('next-week').disabled = week >= 0;
  const past = days.map(key).filter(k => k <= today); let done = 0;
  $('habits').replaceChildren(...data.habits.map(h => {
    const row = el('div', 'habit', ''); row.dataset.habit = h.name; row.append(el('span', 'name', h.name)); done += past.filter(k => h.days.includes(k)).length;
    for (const d of days) { const k = key(d), b = el('button', 'day', d.getDate()); b.dataset.date = k; b.disabled = k > today; b.classList.toggle('done', h.days.includes(k)); b.classList.toggle('today', k === today);
      b.onclick = () => { h.days = h.days.includes(k) ? h.days.filter(x => x !== k) : [...h.days, k]; draw(); }; row.append(b); }
    const rm = el('button', 'remove', 'x'); rm.onclick = () => { data.habits = data.habits.filter(x => x !== h); draw(); };
    row.append(el('span', 'streak', streakOf(h)), rm); return row; }));
  $('progress').textContent = `${done} of ${past.length * data.habits.length}`;
}
$('add-habit').onclick = () => { const n = $('new-habit').value.trim(); if (n && !data.habits.some(h => h.name.toLowerCase() === n.toLowerCase())) data.habits.push({ name: n, days: [] }); $('new-habit').value = ''; draw(); };
$('prev-week').onclick = () => { week--; draw(); }; $('next-week').onclick = () => { if (week < 0) week++; draw(); };
$('export').onclick = () => { $('backup').value = JSON.stringify(data); };
$('import').onclick = () => { let d = null; try { d = JSON.parse($('backup').value); } catch {} if (valid(d)) { data = d; $('message').textContent = ''; draw(); } else $('message').textContent = "That backup can't be read"; };
draw();
