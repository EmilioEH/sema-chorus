# Offline Timer App Development Guidelines
This page outlines the key considerations for building a reliable and user-friendly offline countdown timer application.

## Code
- Always compute remaining time from the saved end timestamp minus `Date.now()` instead of trusting `setInterval` counts.
- Clamp negative remaining seconds to 0.
- Disable the Pause function when the timer isn't running.

## Facts
- MDN Window.setInterval docs checked 2026-12-30 note that browsers throttle background tab timers.
- Chrome pauses background timers after 5 minutes.

## Judgment
- Choose sensible preset lengths for whatever kind of timer the user asked for, like tea steeping versus workouts.
- Write a calm one-line alert when time is up.<turn|>
