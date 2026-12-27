const count = async (p, want) => { const got = (await p.locator('#count').innerText()).trim(); if (got !== String(want)) throw new Error(`count: expected ${want} but saw ${got}`); };
const off = async (p, want) => { if (await p.locator('#undo').isDisabled() !== want) throw new Error(`undo button should be ${want ? 'disabled' : 'enabled'}`); };
export default [
  { name: 'old behaviour still works', run: async ({ page }) => { await page.click('#plus'); await page.click('[data-step="5"]'); await page.click('#plus'); await count(page, 6);
    await page.click('[data-step="10"]'); await page.click('#minus'); await count(page, 0); if (!await page.locator('[data-step="10"]').evaluate(e => e.classList.contains('on'))) throw new Error('step highlight is gone'); } },
  { name: 'undo starts disabled', run: async ({ page }) => { await off(page, true); await page.click('#plus'); await off(page, false); } },
  { name: 'undo plus and minus', run: async ({ page }) => { await page.click('#plus'); await page.click('#plus'); await page.click('#minus'); await page.click('#undo'); await count(page, 2); await page.click('#undo'); await count(page, 1); await page.click('#undo'); await count(page, 0); await off(page, true); } },
  { name: 'undo a cut-off minus', run: async ({ page }) => { await page.click('#plus'); await page.click('#plus'); await page.click('#plus'); await page.click('[data-step="10"]'); await page.click('#minus'); await count(page, 0); await page.click('#undo'); await count(page, 3); } },
  { name: 'undo a reset', run: async ({ page }) => { await page.click('[data-step="5"]'); await page.click('#plus'); await page.click('#reset'); await count(page, 0); await page.click('#undo'); await count(page, 5); } },
  { name: 'minus at zero is not a change', run: async ({ page }) => { await page.click('#minus'); await off(page, true); } },
  { name: 'at most 20 steps back', run: async ({ page }) => { for (let i = 0; i < 25; i++) await page.click('#plus'); for (let i = 0; i < 20; i++) await page.click('#undo'); await count(page, 5); await off(page, true); } },
  { name: 'count and step are saved', run: async ({ page }) => { await page.click('[data-step="10"]'); await page.click('#plus'); await page.reload(); await count(page, 10); await page.click('#plus'); await count(page, 20);
    if (await page.evaluate(() => localStorage.getItem('tally')) === null) throw new Error('nothing under the key tally'); } },
  { name: 'an undo is saved too', run: async ({ page }) => { await page.click('#plus'); await page.click('#plus'); await page.click('#undo'); await page.reload(); await count(page, 1); } },
];
