const add = async (p, f, b) => { await p.fill('#front', f); await p.fill('#back', b); await p.click('#add'); };
const txt = (p, id) => p.locator('#' + id).innerText().then(s => s.trim());
const is = async (p, id, want) => { const got = await txt(p, id); if (got !== want) throw new Error(`${id}: expected ${want} but saw ${got}`); };
const items = async p => (await p.locator('#deck li').allInnerTexts()).map(s => s.trim());
const same = (g, w, what) => { if (JSON.stringify(g) !== JSON.stringify(w)) throw new Error(`${what}: expected ${JSON.stringify(w)} but saw ${JSON.stringify(g)}`); };
export default [
  { name: 'empty deck state', run: async ({ page }) => {
    await is(page, 'card-text', 'No cards'); await is(page, 'total-count', '0'); await is(page, 'review-count', '0');
    if (!await page.locator('#flip').isDisabled()) throw new Error('flip should be disabled when empty');
  } },
  { name: 'blank add ignored', run: async ({ page }) => {
    await add(page, '   ', 'ans'); await add(page, 'q', '   ');
    await is(page, 'total-count', '0');
  } },
  { name: 'add shows card and counts', run: async ({ page }) => {
    await add(page, 'Capital of Japan?', 'Tokyo'); await add(page, '2+2?', '4');
    await is(page, 'total-count', '2'); await is(page, 'review-count', '2'); await is(page, 'card-text', 'Capital of Japan?');
    same(await items(page), ['Capital of Japan?', '2+2?'], 'deck');
  } },
  { name: 'flip toggles front and back', run: async ({ page }) => {
    await add(page, 'Q1', 'A1');
    if (await page.getAttribute('#card-text', 'data-side') !== 'front') throw new Error('should start front');
    await page.click('#flip'); await is(page, 'card-text', 'A1');
    if (await page.getAttribute('#card-text', 'data-side') !== 'back') throw new Error('should be back');
    await page.click('#flip'); await is(page, 'card-text', 'Q1');
  } },
  { name: 'know marks known and advances', run: async ({ page }) => {
    await add(page, 'Q1', 'A1'); await add(page, 'Q2', 'A2');
    await page.click('#flip'); await page.click('#know');
    await is(page, 'card-text', 'Q2'); await is(page, 'review-count', '1');
    if (await page.getAttribute('#card-text', 'data-side') !== 'front') throw new Error('should reset to front');
  } },
  { name: 'review filter hides known cards', run: async ({ page }) => {
    await add(page, 'Q1', 'A1'); await add(page, 'Q2', 'A2');
    await page.click('#know');
    await page.selectOption('#filter', 'review');
    same(await items(page), ['Q2'], 'review deck');
    await is(page, 'card-text', 'Q2');
  } },
  { name: 'review again returns known card to review', run: async ({ page }) => {
    await add(page, 'Q1', 'A1'); await add(page, 'Q2', 'A2');
    await page.click('#know'); await is(page, 'review-count', '1');
    await page.locator('#deck li', { hasText: 'Q1' }).click();
    await page.click('#again'); await is(page, 'review-count', '2');
  } },
  { name: 'all cards known shows No cards under review filter', run: async ({ page }) => {
    await add(page, 'Q1', 'A1'); await page.selectOption('#filter', 'review');
    await page.click('#know');
    await is(page, 'card-text', 'No cards'); await is(page, 'review-count', '0'); same(await items(page), [], 'empty review');
  } },
  { name: 'clicking deck item selects it', run: async ({ page }) => {
    await add(page, 'Q1', 'A1'); await add(page, 'Q2', 'A2');
    await page.click('#flip');
    await page.locator('#deck li', { hasText: 'Q2' }).click();
    await is(page, 'card-text', 'Q2');
    if (await page.getAttribute('#card-text', 'data-side') !== 'front') throw new Error('selecting should reset to front');
  } },
  { name: 'delete removes active card', run: async ({ page }) => {
    await add(page, 'Q1', 'A1'); await add(page, 'Q2', 'A2');
    await page.click('#delete');
    await is(page, 'total-count', '1'); same(await items(page), ['Q2'], 'after delete'); await is(page, 'card-text', 'Q2');
  } },
  { name: 'persists across reload', run: async ({ page }) => {
    await add(page, 'Q1', 'A1'); await add(page, 'Q2', 'A2'); await page.click('#know');
    await page.reload();
    await is(page, 'total-count', '2'); await is(page, 'review-count', '1');
    await page.selectOption('#filter', 'review'); same(await items(page), ['Q2'], 'after reload');
  } },
];
