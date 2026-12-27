const pad = n => String(n).padStart(2, '0');
const key = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const plus = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);
const monday = d => plus(d, -((d.getDay() + 6) % 7));
const short = d => d.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
