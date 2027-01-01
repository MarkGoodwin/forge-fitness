# Test plan

## Automatic

`scripts/check.sh`: 139 unit tests, all passing on January 1, 2027.
`scripts/device-tests.sh`: 31 device tests on an Android 17 emulator, all passing on the same day.

| Area | Where |
|---|---|
| Schedules, streaks, daylight saving, volume, 1-rep max, records | `DomainTest` |
| Chart ranges, completion rates, axis values | `AnalyticsTest` |
| Activities, midnight, time zones, workouts, rest, circuits, swaps, programs, editing history | `RepositoryTest` |
| Import twice, changed files, bad files, backup, restore, CSV | `TransferTest` |
| Suggested weights, warm-ups, steps and units, search by equipment and time | `ProgressionTest` |
| Suggestions from logged workouts, presets, archiving a season | `RepositoryTest` |
| Presets and how-to text in library files, old backups, the example file | `TransferTest` |
| Streak freezes | `DomainTest` |
| Levels, injuries, age, first weights, third easy day | `ProgressionTest` |
| Dailies by level, easier workouts, skipped and swapped exercises | `RepositoryTest`, `JourneyTest` (device) |
| History search and filters, records per workout | `HistoryTest` |
| Countdown steps, rest and spoken words | `CountdownTest` |
| Recovery plans, goals, sets per muscle, seasons, next level, shorter workouts, groups on Train | `CareTest` |
| Undo, countdown weights, a run of dailies, hurt sets, goals, recovery, adding to deleting a program | `JourneyTest` (device) |
| Daily quote: no repeats in 150 days, more quotes on one day, same quote after a restart, backups, the 150 entries | `QuoteTest` |
| Daily quote on Today, paging, favorites, past quotes and filters | `JourneyTest` (device) |
| Color contrast in both themes and all five colors | `ContrastTest` |
| Widget rows that fit, next midnight | `WidgetLogicTest` |
| Checklist and widget in step, workout through to history, editing, charts, touch size and labels | `JourneyTest` (device) |
| Database opens from the saved schema and keeps its rows | `MigrationTest` (device) |

The migration test goes from schema version 1 to 8, and from 7 to 8 with a saved quote. `JourneyTest` also records a suggested weight with one tap and finds a workout by muscle.

## Checked by hand on the emulator

| Check | Result |
|---|---|
| Process killed during a workout: sets and rest alarm kept | Pass |
| Rest alert with the app in the background | Pass |
| Widget tap after the process was killed; both widgets agree | Pass |
| Midnight: the clock was set to 23:59:50, and the widgets had changed when checked at 00:00:05 | Pass |
| Widgets after a restart | Pass |
| Widget activity choice, order and resize | Pass |
| Backup, import and restore through the file picker, in the signed release | Pass |
| Update from 0.1.0 to 1.0.0 keeps data | Pass |
| Update from 1.0.0 to 1.1.0, and to 1.2.0, keeps data | Pass |
| Update from 1.2.0 to 1.3.0 keeps checks and seasons, and a large private library file adds presets and how-to text | Pass |
| Update from 1.3.0 to 1.4.0 keeps the checks and the workout in progress | Pass |
| Update from 1.4.0 to 1.5.0 keeps the checks and the workout in progress, and the walkthrough does not appear | Pass |
| Update from 1.5.0 to 1.0 opens with the finished workouts, the day's check, the seasons and the workout in progress | Pass |
| Update from 1.0 to an early build of 1.1, then to 1.1, keeps the checks and the quote of the day | Pass |
| A large private library file on Train: 42 dailies in one line; choose, start and edit a program | Pass |
| Evening reminder arrives, and the lock screen hides the details | Pass |
| 3 × 3 widget in light and dark, and after changing the color | Pass |
| Walkthrough on an empty install, all pages, dark and light | Pass |
| New icon in the launcher, logo on Today | Pass |
| Active shoulder injury: bench press and others start skipped, and the swap list marks what to avoid | Pass |
| Same injury in the past: next bench press 187.5 lb, not 190 | Pass |
| Leg raises at beginner: 20 seconds on, 40 off; "Not feeling it today" gives 7 sets | Pass |
| A missed day after a full week shows the freeze mark and keeps the streak | Pass |
| Bench press 5 × 5 at 185 lb: warm-ups 45, 95, 130, 160, then 190 lb in the next workout | Pass |
| Switch from winter dailies to spring and back; the day's check is kept | Pass |
| Re-import a changed library: dailies get new text and a day count, and keep their checks | Pass |
| Import a large private library file, start a daily from Today, finish it, see it checked off | Pass |
| Light theme on Today and Progress; 2× text on Today and the active workout | Pass after two fixes |

## Not checked

- A real Pixel 10, including battery saver, its own launcher, and vibration.
- TalkBack and the countdown voice by ear.
- Rotation by hand. The device test recreates the screen, which is similar.
- Opening the APK directly on a phone.
