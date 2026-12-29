const res = p => p.locator('#result').innerText().then(s => s.trim());
const is = async (p, want) => { const got = await res(p); if (got !== want) throw new Error(`expected ${want} but saw ${got}`); };
export default [
  { name: 'starts empty with em dash', run: async ({ page }) => { await is(page, '—'); } },
  { name: 'meters to feet', run: async ({ page }) => { await page.fill('#value', '10'); await is(page, '32.81'); } },
  { name: 'inches to cm exact trim', run: async ({ page }) => { await page.selectOption('#from', 'in'); await page.selectOption('#to', 'cm'); await page.fill('#value', '10'); await is(page, '25.4'); } },
  { name: 'swap units updates result', run: async ({ page }) => { await page.fill('#value', '10'); await is(page, '32.81'); await page.click('#swap'); await is(page, '3.05'); } },
  { name: 'weight kg to lb', run: async ({ page }) => { await page.selectOption('#category', 'weight'); await page.fill('#value', '1'); await is(page, '2.2'); } },
  { name: 'weight g to oz', run: async ({ page }) => { await page.selectOption('#category', 'weight'); await page.selectOption('#from', 'g'); await page.selectOption('#to', 'oz'); await page.fill('#value', '100'); await is(page, '3.53'); } },
  { name: 'temp C to F and negative', run: async ({ page }) => { await page.selectOption('#category', 'temp'); await page.fill('#value', '100'); await is(page, '212'); await page.fill('#value', '-40'); await is(page, '-40'); } },
  { name: 'temp F to C', run: async ({ page }) => { await page.selectOption('#category', 'temp'); await page.click('#swap'); await page.fill('#value', '32'); await is(page, '0'); } },
  { name: 'invalid and negative length show dash', run: async ({ page }) => { await page.fill('#value', '-5'); await is(page, '—'); await page.fill('#value', ''); await is(page, '—'); } },
];
