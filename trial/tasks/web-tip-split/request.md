Make a new small web app called "Tip Split". Put everything in `index.html`, or split it into `index.html`, `style.css` and `app.js`.

It works out what each person pays at a restaurant:

- A number box for the bill (`id="bill"`), a number box for the tip percent (`id="tip"`, starts at 18) and a number box for how many people (`id="people"`, starts at 2).
- Three quick buttons that set the tip percent: `id="tip-15"`, `id="tip-18"` and `id="tip-20"`.
- The results update on their own as I type. No "calculate" button.
- Show the tip amount in `id="tip-amount"`, the total in `id="total"` and what each person pays in `id="each"`. Always as dollars with two decimals, like `$12.50`.
- Each person's share is rounded up to the next cent, so the group never pays too little. For example, $10.00 with no tip for 3 people is `$3.34` each.
- A checkbox `id="round-up"`: when it is on, each person's share is rounded up to the next whole dollar instead, like `$4.00`.
- If the bill is empty or below zero, or there are fewer than 1 people, show `$0.00` in all three places. Never show `NaN`.
