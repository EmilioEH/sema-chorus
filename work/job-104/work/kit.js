// The parts that every small app needs and that are easy to get wrong. Tested once, used everywhere.
const kit = (() => {
  const two = n => String(n).padStart(2, '0');
  const write = d => d.getFullYear() + '-' + two(d.getMonth() + 1) + '-' + two(d.getDate());
  const read = day => { const [y, m, d] = String(day).split('-').map(Number); return new Date(y, m - 1, d, 12); };
  const load = (name, start) => {
    try { const v = JSON.parse(localStorage.getItem(name)); if (v === null || v === undefined) return start; if (start === undefined || start === null) return v;
      if (Array.isArray(start) !== Array.isArray(v) || typeof start !== typeof v) return start; return v; } catch (e) { return start; }
  };
  const save = (name, value) => { localStorage.setItem(name, JSON.stringify(value)); return value; };
  const today = () => write(new Date());
  const addDays = (day, n) => { const d = read(day); d.setDate(d.getDate() + Number(n)); return write(d); };
  const daysBetween = (a, b) => Math.round((read(b) - read(a)) / 86400000);
  const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  const sayDay = day => { const n = daysBetween(today(), day); if (n === 0) return 'today'; if (n === 1) return 'tomorrow'; if (n === -1) return 'yesterday';
    const d = read(day); return months[d.getMonth()] + ' ' + d.getDate() + (d.getFullYear() === new Date().getFullYear() ? '' : ', ' + d.getFullYear()); };
  const due = (day, every) => { const n = daysBetween(today(), Number(every) ? addDays(day, every) : day); return n === 0 ? 'today' : n > 0 ? 'in ' + n + (n === 1 ? ' day' : ' days') : -n + (n === -1 ? ' day late' : ' days late'); };
  const clock = s => { s = Math.max(0, Math.round(s)); const h = Math.floor(s / 3600); return (h ? h + ':' + two(Math.floor(s % 3600 / 60)) : Math.floor(s / 60)) + ':' + two(s % 60); };
  const ends = () => load('kit-timers', {});
  const startTimer = (name, minutes) => { const t = ends(); t[name] = Date.now() + Number(minutes) * 60000; save('kit-timers', t); };
  const stopTimer = name => { const t = ends(); delete t[name]; save('kit-timers', t); };
  const secondsLeft = name => { const end = ends()[name]; return end === undefined ? null : Math.max(0, Math.ceil((end - Date.now()) / 1000)); };
  const timers = () => Object.keys(ends()).map(name => ({ name, left: secondsLeft(name) }));
  const everySecond = draw => { draw(); setInterval(draw, 1000); document.addEventListener('visibilitychange', () => { if (!document.hidden) draw(); }); };
  let last = 0; const newId = () => 'id' + (last = Math.max(Date.now(), last + 1));
  const money = n => (Math.round((Number(n) + Number.EPSILON) * 100) / 100).toFixed(2);
  return { load, save, newId, today, addDays, daysBetween, sayDay, due, money, clock, startTimer, stopTimer, timers, secondsLeft, everySecond };
})();
