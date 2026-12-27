const set = async (p, text, from, to) => { await p.fill('#ingredients', text); await p.fill('#from', String(from)); await p.fill('#to', String(to)); };
const got = async p => (await p.locator('#result li').allTextContents()).map(s => s.trim());
const same = async (p, want) => { const g = await got(p); if (JSON.stringify(g) !== JSON.stringify(want)) throw new Error(`expected ${JSON.stringify(want)} but saw ${JSON.stringify(g)}`); };
export default [
  { name: 'starting values', run: async ({ page }) => { if (await page.inputValue('#from') !== '4' || await page.inputValue('#to') !== '4') throw new Error('starting values are wrong'); } },
  { name: 'whole numbers', run: async ({ page }) => { await set(page, '2 eggs\n\n3 onions', 2, 4); await same(page, ['4 eggs', '6 onions']); } },
  { name: 'decimals and fractions', run: async ({ page }) => { await set(page, '1.5 cups milk\n1/2 tsp salt\n1 1/2 cups flour', 4, 8); await same(page, ['3 cups milk', '1 tsp salt', '3 cups flour']); } },
  { name: 'writes cook fractions', run: async ({ page }) => { await set(page, '1 cup rice\n1 1/2 cups flour\n2 cups stock', 4, 6); await same(page, ['1 1/2 cup rice', '2 1/4 cups flour', '3 cups stock']); await set(page, '1 cup rice\n2 cups stock', 3, 1); await same(page, ['1/3 cup rice', '2/3 cups stock']); } },
  { name: 'closest fraction', run: async ({ page }) => { await set(page, '1 cup oil\n2 cups water', 5, 2); await same(page, ['1/3 cup oil', '3/4 cups water']); await set(page, '1 cup oil', 10, 19); await same(page, ['2 cup oil']); } },
  { name: 'never zero', run: async ({ page }) => { await set(page, '1/4 tsp nutmeg', 8, 1); await same(page, ['1/4 tsp nutmeg']); } },
  { name: 'ten or more is whole', run: async ({ page }) => { await set(page, '25 g butter\n7 oz pasta', 2, 3); await same(page, ['38 g butter', '11 oz pasta']); } },
  { name: 'lines without a number', run: async ({ page }) => { await set(page, 'salt to taste\nabout 2 limes', 1, 5); await same(page, ['salt to taste', 'about 2 limes']); } },
  { name: 'ranges', run: async ({ page }) => { await set(page, '2-3 carrots', 1, 2); await same(page, ['4-6 carrots']); await set(page, '2-3 bay leaves', 12, 1); await same(page, ['1/4 bay leaves']); } },
  { name: 'copy', run: async ({ page, context }) => { await context.grantPermissions(['clipboard-read', 'clipboard-write']); await set(page, '2 eggs\n1 lime', 1, 2); await page.click('#copy'); await page.waitForFunction(() => document.getElementById('status').textContent.trim() === 'Copied'); const t = (await page.evaluate(() => navigator.clipboard.readText())).trim(); if (t.replace(/\r/g, '') !== '4 eggs\n2 lime') throw new Error(`copied ${JSON.stringify(t)}`); } },
  { name: 'remembers', run: async ({ page }) => { await set(page, '2 eggs', 2, 6); await page.reload(); await same(page, ['6 eggs']); if (await page.inputValue('#to') !== '6') throw new Error('the number was lost'); } },
  { name: 'bad numbers', run: async ({ page }) => { await set(page, '2 eggs', '', 6); await same(page, ['2 eggs']); await set(page, '2 eggs', 2, 0); await same(page, ['2 eggs']); } },
];
