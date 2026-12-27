const text = (p, id) => p.locator('#' + id).innerText().then(s => s.trim());
const is = async (p, id, want) => { const got = await text(p, id); if (got !== want) throw new Error(`${id}: expected ${want} but saw ${got}`); };
const fill = async (p, o) => { for (const [k, v] of Object.entries(o)) await p.fill('#' + k, String(v)); };
export default [
  { name: 'starting values', run: async ({ page }) => {
    if (await page.inputValue('#tip') !== '18' || await page.inputValue('#people') !== '2') throw new Error('starting values are wrong');
    await is(page, 'each', '$0.00'); } },
  { name: 'basic sum', run: async ({ page }) => { await fill(page, { bill: 50, tip: 20, people: 4 });
    await is(page, 'tip-amount', '$10.00'); await is(page, 'total', '$60.00'); await is(page, 'each', '$15.00'); } },
  { name: 'rounds up to a cent', run: async ({ page }) => { await fill(page, { bill: 10, tip: 0, people: 3 }); await is(page, 'each', '$3.34'); } },
  { name: 'exact cents are not pushed up', run: async ({ page }) => { await fill(page, { bill: 1.1, tip: 0, people: 1 }); await is(page, 'each', '$1.10');
    await fill(page, { bill: 32.4, tip: 0, people: 3 }); await is(page, 'each', '$10.80'); } },
  { name: 'quick buttons', run: async ({ page }) => { await fill(page, { bill: 100, people: 1 }); await page.click('#tip-15'); await is(page, 'tip-amount', '$15.00');
    await page.click('#tip-20'); await is(page, 'tip-amount', '$20.00'); if (await page.inputValue('#tip') !== '20') throw new Error('the tip box did not change'); } },
  { name: 'round to whole dollars', run: async ({ page }) => { await fill(page, { bill: 10, tip: 0, people: 3 }); await page.check('#round-up'); await is(page, 'each', '$4.00');
    await page.uncheck('#round-up'); await is(page, 'each', '$3.34'); } },
  { name: 'whole dollars stay the same', run: async ({ page }) => { await fill(page, { bill: 30, tip: 0, people: 3 }); await page.check('#round-up'); await is(page, 'each', '$10.00'); } },
  { name: 'bad input', run: async ({ page }) => { for (const o of [{ bill: '', people: 2 }, { bill: -5, people: 2 }, { bill: 20, people: 0 }, { bill: 20, people: '' }]) {
    await fill(page, o); await is(page, 'each', '$0.00'); await is(page, 'total', '$0.00'); await is(page, 'tip-amount', '$0.00'); } } },
];
