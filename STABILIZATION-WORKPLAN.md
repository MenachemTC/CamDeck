# CamDeck stabilization workplan

Baseline v1.0.37. Evidence: code review, not device testing.

## P0: Data safety
- [x] Stop forced sync from clearing existing calendar event IDs.
- [x] Do not recreate calendar events deleted outside CamDeck without user review.
- [x] Do not silently substitute a local calendar for an unavailable selected calendar.
- [x] Reattempt incomplete daily sync rather than treating it as successful.
- [ ] Restore confirmation and merge conflict handling.
- [ ] Backup file atomic writes, ownership after reinstall and verified retention.
- [ ] Include saved Torah facts and vorts in backup/restore.

## P1: AI
- [ ] Serialize concurrent daily quota reservations.
- [ ] Midnight and Hebrew-date rollover test cases.
- [ ] Validate AI fields and source claims; never guess missing parsha.
- [ ] Keep old answer visible during failed refresh.

## P1: Calendar, zmanim and UI
- [ ] Test all-day, recurring, DST, timezone and multi-day Yom Tov behavior.
- [ ] Test calendar duplication prevention on a disposable test calendar.
- [ ] Test responsive clock and dialog layouts on target tablet.

## Release gates
- [ ] GitHub Android build passes after latest changes.
- [ ] Restore a real backup on a disposable emulator/device.
- [ ] Review all new code for credentials, data loss and regressions.

Only check an item when there is implementation evidence. A passing build is not a device test.
