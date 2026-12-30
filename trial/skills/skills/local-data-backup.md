# Local data backup

Save app state, notes, and user-kept builds reliably on the phone so crashes, upgrades, folding, or accidental taps never lose data.

## Code
- Write state updates to a temporary `.new` file first and atomically rename it over the live file so a mid-write crash cannot corrupt saved JSON.
- Configure the JSON decoder to ignore unknown keys and supply default values for every newly added field so older saves load cleanly after upgrades.
- Keep a pointer to the last accepted build folder (`kept`) and retain `keptBefore` so reopening a decision restores the prior working version.
- Gate destructive actions (`Start over`, deleting a model, clearing notes) behind an explicit confirmation step or a 10-second Undo window.

## Facts
- Android refuses to install an APK signed with a different key over `com.emilioeh.semachorus.preview`, and uninstalling the old app deletes saved data and the downloaded model (`app/README.md`, 2026-12-30).
- Saved state lives in a single serializable `World` value persisted with `kotlinx.serialization` and written via `file.path + ".new"` rename (`app/src/main/java/com/emilioeh/semachorus/ChorusModel.kt`, checked 2026-12-30).
- Undo stays available for 10 seconds after user decisions (`app/README.md`, 2026-12-30).

## Judgment
- Choose which user drafts, scroll positions, and settings must survive folding, backgrounding, or app restarts.
- Decide whether a failed load should recover cleanly with a fallback message or stop so corrupted data is never silently overwritten.
- Design clear migration wording when an upgrade needs to re-run or retire old saved items.
