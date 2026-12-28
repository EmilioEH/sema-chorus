const KEY = 'pomodoro';
const modeEl = document.getElementById('mode');
const clockEl = document.getElementById('clock');
const cyclesEl = document.getElementById('cycles');
const startBtn = document.getElementById('start-pause');
const resetBtn = document.getElementById('reset');
const skipBtn = document.getElementById('skip');
const workIn = document.getElementById('work-min');
const breakIn = document.getElementById('break-min');

function clamp(val, min, max, fallback) {
  const n = Math.floor(Number(val));
  if (!Number.isFinite(n) || n < min) return fallback;
  return Math.min(max, n);
}

function loadState() {
  try {
    const raw = JSON.parse(localStorage.getItem(KEY) || '{}');
    return {
      workMin: clamp(raw.workMin, 1, 120, 25),
      breakMin: clamp(raw.breakMin, 1, 60, 5),
      cycles: Math.max(0, Math.floor(Number(raw.cycles) || 0))
    };
  } catch {
    return { workMin: 25, breakMin: 5, cycles: 0 };
  }
}

const saved = loadState();
let workMin = saved.workMin;
let breakMin = saved.breakMin;
let cycles = saved.cycles;
let mode = 'Work';
let remaining = workMin * 60;
let timerId = null;

function save() {
  localStorage.setItem(KEY, JSON.stringify({ workMin, breakMin, cycles }));
}

function fmt(sec) {
  const s = Math.max(0, sec);
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

function render() {
  workIn.value = String(workMin);
  breakIn.value = String(breakMin);
  modeEl.textContent = mode;
  clockEl.textContent = fmt(remaining);
  cyclesEl.textContent = String(cycles);
  startBtn.textContent = timerId === null ? 'Start' : 'Pause';
}

function stopTimer() {
  if (timerId !== null) {
    clearInterval(timerId);
    timerId = null;
  }
}

function tick() {
  remaining -= 1;
  if (remaining <= 0) {
    if (mode === 'Work') {
      cycles += 1;
      save();
      mode = 'Break';
      remaining = breakMin * 60;
    } else {
      mode = 'Work';
      remaining = workMin * 60;
    }
  }
  render();
}

startBtn.addEventListener('click', () => {
  if (timerId === null) {
    timerId = setInterval(tick, 1000);
  } else {
    stopTimer();
  }
  render();
});

resetBtn.addEventListener('click', () => {
  stopTimer();
  mode = 'Work';
  remaining = workMin * 60;
  render();
});

skipBtn.addEventListener('click', () => {
  stopTimer();
  mode = mode === 'Work' ? 'Break' : 'Work';
  remaining = (mode === 'Work' ? workMin : breakMin) * 60;
  render();
});

workIn.addEventListener('change', () => {
  workMin = clamp(workIn.value, 1, 120, 1);
  if (timerId === null && mode === 'Work') remaining = workMin * 60;
  save();
  render();
});

breakIn.addEventListener('change', () => {
  breakMin = clamp(breakIn.value, 1, 60, 1);
  if (timerId === null && mode === 'Break') remaining = breakMin * 60;
  save();
  render();
});

render();
