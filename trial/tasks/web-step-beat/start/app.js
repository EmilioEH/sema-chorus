const ROWS = ['Kick', 'Snare', 'Hat', 'Clap'];
const STEPS = 8;

let cells = ROWS.map(() => Array(STEPS).fill(false));
let step = -1;
let timer = null;

const grid = document.getElementById('grid');
const playButton = document.getElementById('play');

function render() {
  grid.innerHTML = '';
  ROWS.forEach((name, r) => {
    const row = document.createElement('div');
    row.className = 'row';
    const label = document.createElement('span');
    label.textContent = name;
    row.append(label);
    for (let s = 0; s < STEPS; s++) {
      const cell = document.createElement('button');
      cell.className = 'cell';
      cell.dataset.row = r;
      cell.dataset.step = s;
      cell.classList.toggle('on', cells[r][s]);
      cell.classList.toggle('now', s === step);
      cell.addEventListener('click', () => {
        cells[r][s] = !cells[r][s];
        render();
      });
      row.append(cell);
    }
    grid.append(row);
  });
}

function tick() {
  step = (step + 1) % STEPS;
  ROWS.forEach((_, r) => {
    if (cells[r][step]) playSound(r);
  });
  render();
}

playButton.addEventListener('click', () => {
  if (timer) {
    clearInterval(timer);
    timer = null;
    step = -1;
    playButton.textContent = 'Play';
    render();
  } else {
    playButton.textContent = 'Stop';
    tick();
    timer = setInterval(tick, 250);
  }
});

render();
