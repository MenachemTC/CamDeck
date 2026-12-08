# CamDeck stabilization workplan

Baseline: v1.0.37. This is a code-review checklist, not evidence of tablet runtime success.

## P0: Protect user data and calendars
- [ ] Never erase a saved calendar event ID just to force resync. Reconcile existing IDs, calendar ownership and provider records before inserts.
- [ ] Never recreate an event that the user deliberately deleted in their calendar; distinguish a missing mirror from a permission failure and offer explicit repair.
- [ ] Do not silently fall back from a selected cloud calendar to a local calendar.
- [ ] Mark daily sync complete only after all provider operations succeed. Retry failures with backoff.
- [ ] Restore backups without creating duplicate calendar events. Confirm before overwriting existing settings.
- [ ] Use an atomic backup write, handle MediaStore ownership after reinstall, and verify backup content before rotating older files.
- [ ] Include saved facts/vorts in the export or explicitly offer a separate archive; never include API secrets.

## P1: AI fact and vort correctness
- [ ] Serialize the quota check, request reservation, completion and reset to prevent concurrent requests exceeding two per day.
- [ ] Use the intended local calendar day and Hebrew date rollover; refresh the counter across midnight while a dialog stays open.
- [ ] Validate AI JSON fields, source attribution and parsha context. If the parsha cannot be established, do not ask the model to guess.
- [ ] Do not replace a saved good answer on a failed refresh; keep prior content visible.
- [ ] Verify provider-specific request and response formats and handle cancellation/timeouts.

## P1: Calendar and zmanim
- [ ] Test candle lighting, havdalah, Yom Tov and multi-day Yom Tov across DST, offline midnight and time-zone changes.
- [ ] Test date selection and multi-day/all-day event handling around UTC/local boundaries.
- [ ] Check duplicate-event suppression and repeat rules including year boundaries.

## P2: Quality and release gates
- [ ] Add deterministic unit tests for backup retention, restore merge, quota races, date rollovers and calendar reconciliation.
- [ ] Run Gradle release build in GitHub Actions; inspect any build failure issue and fix before publishing.
- [ ] Exercise restore and calendar sync on a disposable Android test calendar, not real user data.
- [ ] Test landscape layouts on Galaxy Tab A7 Lite, including clock overflow and modal interactions.
- [ ] Re-review all changes for privacy, accidental data loss, UI regressions and logging of credentials.

Do not mark unchecked items complete without implementation and evidence. A successful build does not prove device behavior.
