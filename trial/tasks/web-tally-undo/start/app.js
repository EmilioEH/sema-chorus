let count = 0;
let step = 1;

const countEl = document.getElementById('count');
const stepButtons = [...document.querySelectorAll('#steps button')];

function render() {
  countEl.textContent = count;
  for (const b of stepButtons) b.classList.toggle('on', Number(b.dataset.step) === step);
}

document.getElementById('plus').addEventListener('click', () => {
  count += step;
  render();
});

document.getElementById('minus').addEventListener('click', () => {
  count = Math.max(0, count - step);
  render();
});

document.getElementById('reset').addEventListener('click', () => {
  count = 0;
  render();
});

for (const b of stepButtons) {
  b.addEventListener('click', () => {
    step = Number(b.dataset.step);
    render();
  });
}

render();
