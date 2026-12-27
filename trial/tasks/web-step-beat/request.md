This is my small beat maker: a grid of 4 sounds by 8 steps. Playing works and loops. Please add:

1. **Tempo.** A slider `id="tempo"` from 60 to 180 (starts at 120), with the number next to it in `id="tempo-value"`. One step is half a beat, so at 120 a step takes 250 milliseconds. Changing the tempo while it plays must change the speed right away, without going back to the first step.
2. **Four patterns.** Buttons with `class="pattern"` and `data-pattern="A"`, `"B"`, `"C"`, `"D"`. Each pattern has its own grid. The chosen one has the class `on` (A at the start). Changing the pattern while it plays keeps playing from the same step.
3. **Copy and paste.** `id="copy"` remembers the pattern on screen, `id="paste"` puts it into the pattern on screen. Paste is disabled until something was copied. Changing the first pattern later must not change the pasted one.
4. **Clear.** `id="clear"` empties the pattern on screen only.
5. **Mute.** Each row gets a button `class="mute"` with `data-row="0"` to `"3"`. A muted row keeps its steps but makes no sound; its button has the class `on`. Mute is the same for all patterns.
6. **Saving.** The four patterns, the tempo, the chosen pattern and the mutes are kept in `localStorage` under the key `step-beat`.

Keep using `playSound(row)` from `sound.js` for every sound, and keep the class `now` on the cells of the step that is playing. Keep the class `on` for cells that are switched on.
