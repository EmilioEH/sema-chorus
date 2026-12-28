const KEY = 'flashcards';
const frontIn = document.getElementById('front');
const backIn = document.getElementById('back');
const addBtn = document.getElementById('add');
const filterEl = document.getElementById('filter');
const totalEl = document.getElementById('total-count');
const reviewEl = document.getElementById('review-count');
const cardEl = document.getElementById('card-text');
const flipBtn = document.getElementById('flip');
const knowBtn = document.getElementById('know');
const againBtn = document.getElementById('again');
const delBtn = document.getElementById('delete');
const deckEl = document.getElementById('deck');

let cards = [];
try {
  const parsed = JSON.parse(localStorage.getItem(KEY) || '[]');
  if (Array.isArray(parsed)) {
    cards = parsed.filter(c => c && typeof c.front === 'string' && typeof c.back === 'string')
      .map(c => ({ front: c.front, back: c.back, known: !!c.known }));
  }
} catch {}

let activeIdx = 0; // index inside filtered list
let side = 'front';

function save() { localStorage.setItem(KEY, JSON.stringify(cards)); }

function visibleIndices() {
  const out = [];
  cards.forEach((c, i) => {
    if (filterEl.value === 'all' || !c.known) out.push(i);
  });
  return out;
}

function render() {
  totalEl.textContent = String(cards.length);
  reviewEl.textContent = String(cards.filter(c => !c.known).length);
  const idxs = visibleIndices();
  if (idxs.length === 0) {
    activeIdx = 0;
    side = 'front';
    cardEl.textContent = 'No cards';
    cardEl.dataset.side = 'front';
    for (const b of [flipBtn, knowBtn, againBtn, delBtn]) b.disabled = true;
  } else {
    if (activeIdx >= idxs.length) activeIdx = 0;
    if (activeIdx < 0) activeIdx = 0;
    const card = cards[idxs[activeIdx]];
    cardEl.textContent = side === 'front' ? card.front : card.back;
    cardEl.dataset.side = side;
    for (const b of [flipBtn, knowBtn, againBtn, delBtn]) b.disabled = false;
  }
  deckEl.innerHTML = '';
  idxs.forEach((realIdx, pos) => {
    const li = document.createElement('li');
    li.textContent = cards[realIdx].front;
    if (pos === activeIdx) li.classList.add('active');
    if (cards[realIdx].known) li.classList.add('known');
    li.addEventListener('click', () => {
      activeIdx = pos;
      side = 'front';
      render();
    });
    deckEl.appendChild(li);
  });
}

addBtn.addEventListener('click', () => {
  const front = frontIn.value.trim();
  const back = backIn.value.trim();
  if (!front || !back) return;
  cards.push({ front, back, known: false });
  frontIn.value = '';
  backIn.value = '';
  save();
  render();
});

filterEl.addEventListener('change', () => {
  activeIdx = 0;
  side = 'front';
  render();
});

flipBtn.addEventListener('click', () => {
  if (visibleIndices().length === 0) return;
  side = side === 'front' ? 'back' : 'front';
  render();
});

function mark(known) {
  const idxs = visibleIndices();
  if (idxs.length === 0) return;
  const realIdx = idxs[activeIdx];
  cards[realIdx].known = known;
  save();
  side = 'front';
  if (filterEl.value === 'all') {
    activeIdx = (activeIdx + 1) % idxs.length;
  } else if (known) {
    // card removed from review list; keep activeIdx pointing at next card
    const nextIdxs = visibleIndices();
    if (activeIdx >= nextIdxs.length) activeIdx = 0;
  } else {
    activeIdx = (activeIdx + 1) % idxs.length;
  }
  render();
}

knowBtn.addEventListener('click', () => mark(true));
againBtn.addEventListener('click', () => mark(false));

delBtn.addEventListener('click', () => {
  const idxs = visibleIndices();
  if (idxs.length === 0) return;
  cards.splice(idxs[activeIdx], 1);
  save();
  side = 'front';
  const nextIdxs = visibleIndices();
  if (activeIdx >= nextIdxs.length) activeIdx = 0;
  render();
});

render();
