let items = loadItems();

const form = document.getElementById('add-form');
const input = document.getElementById('item');
const list = document.getElementById('list');

function render() {
  list.innerHTML = '';
  const ul = document.createElement('ul');
  for (const item of items) {
    const li = document.createElement('li');
    li.classList.toggle('done', item.done);
    const box = document.createElement('input');
    box.type = 'checkbox';
    box.checked = item.done;
    box.addEventListener('change', () => {
      item.done = box.checked;
      update();
    });
    const span = document.createElement('span');
    span.textContent = item.name;
    li.append(box, span);
    ul.append(li);
  }
  list.append(ul);
}

function update() {
  saveItems(items);
  render();
}

form.addEventListener('submit', (e) => {
  e.preventDefault();
  const name = input.value.trim();
  if (!name) return;
  items.push({ name, done: false });
  input.value = '';
  update();
});

render();
