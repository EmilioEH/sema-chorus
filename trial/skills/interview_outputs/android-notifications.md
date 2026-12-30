# Android Notification Handling Guide
This guide outlines best practices for managing phone notifications within Android applications.

## Code
- Always register a notification channel before posting any notification.
- If `POST_NOTIFICATIONS` permission isn't granted, skip posting silently with an in-app note.
- Draft a short notification title under 40 characters.

## Facts
- Android Developers docs checked 2026-12-30 say Android 13 (API 33) and higher require the runtime `POST_NOTIFICATIONS` permission.
- Android 17 supports live updates on the lock screen.

## Judgment
- Decide whether an event truly deserves interrupting the phone or belongs quietly in the Inbox.<turn|>
