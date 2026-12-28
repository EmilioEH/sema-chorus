const txt = (p, id) => p.locator('#' + id).textContent().then(s => (s || '').trim());
const is = async (p, id, want) => { const got = await txt(p, id); if (got !== want) throw new Error(`${id}: expected ${want} but saw ${got}`); };
export default [
  { name: 'starting defaults', clock: true, run: async ({ page }) => {
    await is(page, 'mode', 'Work'); await is(page, 'clock', '25:00'); await is(page, 'cycles', '0'); await is(page, 'start-pause', 'Start');
  } },
  { name: 'start counts down', clock: true, run: async ({ page }) => {
    await page.click('#start-pause'); await is(page, 'start-pause', 'Pause');
    await page.clock.runFor(5000); await is(page, 'clock', '24:55');
  } },
  { name: 'pause stops countdown', clock: true, run: async ({ page }) => {
    await page.click('#start-pause'); await page.clock.runFor(3000);
    await page.click('#start-pause'); await is(page, 'start-pause', 'Start');
    await page.clock.runFor(5000); await is(page, 'clock', '24:57');
  } },
  { name: 'work completion increments cycles and enters break', clock: true, run: async ({ page }) => {
    await page.fill('#work-min', '1'); await page.dispatchEvent('#work-min', 'change');
    await page.fill('#break-min', '2'); await page.dispatchEvent('#break-min', 'change');
    await is(page, 'clock', '01:00');
    await page.click('#start-pause'); await page.clock.runFor(60000);
    await is(page, 'mode', 'Break'); await is(page, 'cycles', '1'); await is(page, 'clock', '02:00');
  } },
  { name: 'break completion returns to work', clock: true, run: async ({ page }) => {
    await page.fill('#work-min', '1'); await page.dispatchEvent('#work-min', 'change');
    await page.fill('#break-min', '1'); await page.dispatchEvent('#break-min', 'change');
    await page.click('#start-pause'); await page.clock.runFor(120000);
    await is(page, 'mode', 'Work'); await is(page, 'cycles', '1'); await is(page, 'clock', '01:00');
  } },
  { name: 'reset preserves cycles and stops', clock: true, run: async ({ page }) => {
    await page.fill('#work-min', '1'); await page.dispatchEvent('#work-min', 'change');
    await page.click('#start-pause'); await page.clock.runFor(62000);
    await page.click('#reset');
    await is(page, 'mode', 'Work'); await is(page, 'clock', '01:00'); await is(page, 'cycles', '1'); await is(page, 'start-pause', 'Start');
  } },
  { name: 'skip switches mode without incrementing cycles', clock: true, run: async ({ page }) => {
    await page.click('#skip'); await is(page, 'mode', 'Break'); await is(page, 'clock', '05:00'); await is(page, 'cycles', '0');
    await page.click('#skip'); await is(page, 'mode', 'Work'); await is(page, 'clock', '25:00');
  } },
  { name: 'changing work duration while stopped updates clock', clock: true, run: async ({ page }) => {
    await page.fill('#work-min', '15'); await page.dispatchEvent('#work-min', 'change'); await is(page, 'clock', '15:00');
  } },
  { name: 'invalid duration clamped to minimum 1', clock: true, run: async ({ page }) => {
    await page.fill('#work-min', '0'); await page.dispatchEvent('#work-min', 'change'); await is(page, 'clock', '01:00');
  } },
  { name: 'settings and cycles persist across reload', clock: true, run: async ({ page }) => {
    await page.fill('#work-min', '1'); await page.dispatchEvent('#work-min', 'change');
    await page.fill('#break-min', '3'); await page.dispatchEvent('#break-min', 'change');
    await page.click('#start-pause'); await page.clock.runFor(60000);
    await page.reload();
    await is(page, 'cycles', '1');
    if (await page.inputValue('#work-min') !== '1' || await page.inputValue('#break-min') !== '3') throw new Error('durations did not persist');
  } },
];
