This is my tally counter. Please add two things to it.

1. **Undo.** Add an "Undo" button (`id="undo"`) that takes back the last change, one tap at a time, as far back as 20 changes. A change is a plus, a minus or a reset. When there is nothing to take back, the button must be disabled.
2. **Saving.** Keep both the count and the step size in `localStorage` under the key `tally`, so they are still there after I close and reopen the page. The undo history does not need to be saved.

Everything that works now must keep working: the count never goes below 0, and the step buttons still highlight with the class `on`. A minus at 0 changes nothing, so it must not add anything to undo.
