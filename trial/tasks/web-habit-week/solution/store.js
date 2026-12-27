const KEY = 'habit-week';
const valid = d => !!d && Array.isArray(d.habits) && d.habits.every(h => h && typeof h.name === 'string' && Array.isArray(h.days));
function load() { try { const d = JSON.parse(localStorage.getItem(KEY)); if (valid(d)) return d; } catch {} return { habits: [] }; }
const save = d => localStorage.setItem(KEY, JSON.stringify(d));
