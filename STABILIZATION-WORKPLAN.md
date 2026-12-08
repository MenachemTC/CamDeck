# CamDeck stabilization workplan

Baseline v1.0.37. A build passing does not mean the tablet was tested.

## P0: Data safety
- [x] Force sync no longer clears existing calendar event IDs.
- [x] Missing calendar copies are not silently recreated.
- [x] Unavailable selected calendars do not silently fall back to local storage.
- [x] Daily sync completion is recorded only after successful event writes.
- [x] Backups are written as unique files, read back for verification, then published; no overwrite of an old good backup.
- [x] Backup restore validates its payload, preserves known mirror IDs and does not auto-insert restored events.
- [ ] Add explicit confirmation and merge conflict preview before replacing settings on restore.
- [ ] Verify MediaStore ownership and retention on a reinstalled Android tablet.
- [ ] Include saved Torah facts and vorts in backup and restore.

## P1: AI
- [ ] Serialize concurrent daily quota reservations.
- [ ] Test midnight and Hebrew-date rollover.
- [ ] Validate AI fields and source claims; never guess a missing parsha.
- [ ] Keep old answer visible during failed refresh.

## P1: Calendar, zmanim and UI
- [ ] Test all-day, recurring, DST, timezone and multi-day Yom Tov behavior.
- [ ] Test calendar reconciliation on a disposable calendar.
- [ ] Test responsive clock and dialog layouts on target tablet.

## Release gates
- [ ] Android build passes after these latest commits.
- [ ] Restore a backup on a disposable device.
- [ ] Review the latest changes for privacy, data loss and regressions.

Unfinished items are not claimed as fixed.
