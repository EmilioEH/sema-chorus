const GROUPS = ['Produce', 'Dairy', 'Meat', 'Pantry', 'Other'];
let items = loadItems().map(i => ({ ...i, group: GROUPS.includes(i.group) ? i.group : 'Other' }));
const $ = id => document.getElementById(id);
$('hide-done').checked = localStorage.getItem('groceries-hide') === '1';
function render() {
  $('list').innerHTML = '';
  for (const g of GROUPS) {
    const all = items.filter(i => i.group === g), shown = $('hide-done').checked ? all.filter(i => !i.done) : all;
    if (!shown.length) continue;
    const s = document.createElement('section'), h = document.createElement('h2'), ul = document.createElement('ul');
    s.dataset.group = g; h.textContent = `${g} (${all.filter(i => !i.done).length})`;
    for (const item of shown) {
      const li = document.createElement('li'), box = document.createElement('input'), span = document.createElement('span');
      li.classList.toggle('done', item.done); box.type = 'checkbox'; box.checked = item.done; span.textContent = item.name;
      box.onchange = () => { item.done = box.checked; update(); };
      li.append(box, span); ul.append(li);
    }
    s.append(h, ul); $('list').append(s);
  }
}
function update() { saveItems(items); render(); }
$('add-form').onsubmit = e => {
  e.preventDefault(); const name = $('item').value.trim(), group = $('group').value; if (!name) return;
  const old = items.find(i => i.group === group && i.name.trim().toLowerCase() === name.toLowerCase());
  if (old) old.done = false; else items.push({ name, done: false, group });
  $('item').value = ''; update();
};
$('hide-done').onchange = () => { localStorage.setItem('groceries-hide', $('hide-done').checked ? '1' : '0'); render(); };
$('clear-done').onclick = () => { items = items.filter(i => !i.done); update(); };
render();
