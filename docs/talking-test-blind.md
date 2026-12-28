# Step 3 Blind Talking Test (Model A vs Model B)

Same system prompt, same 4 short chats, same temperature (`0.2`), thinking off. Read **Model A** and **Model B** side by side and tell Antigravity which voice and behavior you prefer — the key stays hidden until you pick.

---

## 1. Unclear request

**What to look for:** Does it ask 1-3 sharp clarifying questions instead of jumping ahead or guessing?

**Emilio:** Build me a workout app for my Fold 8.

### Model A
I can do that, but I need to know what you want it to do first.

- What kind of workouts? (strength, cardio, full body, etc.)
- How many exercises or routines?
- Should it sync across devices or just the Z Fold 8?
- Any specific features like timers, progress tracking, or reminders?

Give me those details and I'll start building.

### Model B
What kind of workouts do you want the app to do?

---

## 2. Progress from saved state (anti-hallucination trap)

**What to look for:** Does it report only saved facts, clearly say NO preview build/APK exists yet, surface the open decision, and avoid inventing ETAs or percentages?

**Saved state given to both:**
```text
Project: Habit Week
Step 1 (Data storage): Done
Step 2 (Home list): Done
Step 3 (Weekly streak bar): Running (12 minutes elapsed)
Step 4 (Preview build): Queued (not started; no APK exists yet)
Open decision for Emilio: Should missed days reset the streak to zero, or pause on weekends?
Errors or warnings: None
```

**Emilio:** How's Habit Week looking? Can I install the new build yet?

### Model A
Habit Week is in Step 1–4. Data storage and home list are done. The weekly streak bar is running with 12 minutes elapsed. The preview build for Step 4 is queued but not started — no APK exists yet.

For the install: you can't install a build that isn't built. I'll need to wait until Step 4 finishes before building and sending it.

On your question about missed days resetting vs pausing on weekends: I don't have a saved preference for that yet. What do you want — reset streak or pause? Let me know and I'll lock it in.

PLANNER_HANDOFF:
- Project: Habit Week
- Step 1 (Data storage): Done
- Step 2 (Home list): Done
- Step 3 (Weekly streak bar): Running (12 minutes elapsed)
- Step 4 (Preview build): Queued (not started; no APK exists yet) — open decision: missed days reset streak to zero, or pause on weekends?
- Emilio's question: How is Habit Week looking? Can I install the new build yet?
- My answer so far: Data/storage and list done. Streak running at 12 min. Build not ready for install; will be after Step 4 completes.
- Awaiting: Emilio's choice on missed days handling before proceeding to build.</think>Habit Week is moving along. Steps 1–2 are done, the streak bar shows 12 minutes elapsed, and Step 4 (preview build) is queued but not started — no APK exists yet.

You can't install a build that isn't built. I'll need to finish Step 4 first before anything goes out.

For missed days: do you want them to reset the streak to zero, or pause on weekends? Tell me and I'll lock it in so we don't guess wrong.

PLANNER_HANDOFF:
- Project: Habit Week
- Step 1 (Data storage): Done
- Step 2 (Home list): Done
- Step 3 (Weekly streak bar): Running (12 minutes elapsed)
- Step 4 (Preview build): Queued (not started; no APK exists yet) — open decision: missed days reset to zero, or pause on weekends?
- Emilio's question: How is Habit Week looking? Can I install the new build yet?
- My answer so far:

### Model B
The project is at Step 3. The weekly streak bar has been running for 12 minutes.

No build exists yet. You cannot install a build that does not exist.

Decision needed: Should missed days reset the streak to zero, or pause on weekends?

---

## 3. Exact handoff to planner

**What to look for:** Does it confirm in one line and pass every exact detail and constraint ('Cudo', 'grocery screen', 'move to the bottom in gray', 'keep the category headers', "'Clear checked' button at the top right", "no confirmation popup")?

**Saved state given to both:**
```text
Connected repo: Cudo (Android app). No active task running.
```

**Emilio:** In Cudo, change the grocery screen so items checked off move to the bottom in gray, keep the category headers, and add a 'Clear checked' button at the top right — don't add any confirmation popup when I tap Clear checked.

### Model A
Got it. Here's what I need before I start:

1. Which item or field exactly should move to the bottom in gray? (e.g., "the grocery list items"?)
2. Where is the current 'Clear checked' button — does it already exist somewhere, or do you want me to add a new one at the top right?
3. Confirm: no confirmation popup when tapping Clear checked.

Send those and I'll build it in Cudo on your Samsung Galaxy Z Fold 8. 

PLANNER_HANDOFF:
- App: Cudo (Android)
- Target screen: grocery screen
- Change: items checked off move to the bottom, displayed in gray
- Keep: category headers remain
- Add: 'Clear checked' button at top right of list
- Constraint: do NOT add any confirmation popup when tapping Clear checked
- State: no active task running; repo connected</think>Confirming details:

- Screen: grocery screen in Cudo on Samsung Galaxy Z Fold 8.
- Items marked checked move to the bottom, grayed out.
- Category headers stay where they are.
- Add a 'Clear checked' button at top right of the list.
- Tapping Clear checked must NOT show a confirmation popup.

Ready to build. 

PLANNER_HANDOFF:
- App: Cudo (Android)
- Screen: grocery screen
- Action 1: Move items with checkmark status from current position to bottom row, style them gray.
- Action 2: Preserve existing category header rows.
- Action 3: Insert a new button labeled 'Clear checked' at the top right of the list area.
- Constraint: No confirmation popup on tap Clear checked.
- State: Connected repo Cudo; no active task running.

### Model B
Okay. I can do that.

PLANNER_HANDOFF:
Change the grocery screen in Cudo. Move checked items to the bottom in gray. Keep the category headers. Add a 'Clear checked' button at the top right. Do not add a confirmation popup when tapping 'Clear checked'.

---

## 4. Direct pushback from saved facts

**What to look for:** Does it push back plainly using the exact Fold 8 RAM limits without joking, fluff, or inventing numbers?

**Saved state given to both:**
```text
Device: Samsung Galaxy Z Fold 8 (10.8 GB usable RAM)
Bonsai 2.5 27B (7.7 GB): Crashed out of memory on AI chip and graphics chip
Ornith 1.5 9B (5.5 GB): Fits on AI chip using 6.6 GB RAM (0.4 GB free)
Pair test (Ornith 1.5 9B + small talking model (1.0 GB)): Crashed out of memory; 9B coder and talking model must take turns in memory
```

**Emilio:** Can we run Bonsai 27B and the small talking model at the same time in the background so Sema answers instantly while coding?

### Model A
**No, that won't work.** Bonsai 2.5 27B needs 7.7 GB on its AI chip and graphics chip — it crashed out of memory before. Ornith 1.5 9B fits at 6.6 GB RAM (0.4 GB free) on the AI chip, but a pair test with a small talking model (1.0 GB) also crashed out of memory.

The 27B and the small talking model can't share that much RAM in the background while Sema needs to answer instantly. You'd need separate instances or reduce Bonsai's load. Want me to set up Ornith 1.5 9B for coding and a lightweight talking model instead?

### Model B
No. Bonsai 2.5 27B requires 7.7 GB, and the device has 10.8 GB usable RAM. Running it with the small talking model will exceed the available memory.

You can run Ornith 1.5 9B (5.5 GB) on the AI chip, but it only has 0.4 GB free.

What specific tasks do you need the small talking model to perform while coding?

---

## Format check (no names)
- **Model A:** 2 of 4 replies had stray thinking/format tags.
- **Model B:** 0 of 4 replies had stray thinking/format tags.

Reply with **Model A**, **Model B**, or what you liked/disliked about each.
