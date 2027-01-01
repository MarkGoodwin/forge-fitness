# Architecture

    Screens (Compose)   Widgets (Glance)   Receivers
            \                 |                /
             repositories: the only code that writes
                              |
                  Room database, DataStore settings

`ForgeApp` creates one of each object. There is no injection framework.

| Folder | Holds |
|---|---|
| `domain/` | Pure rules: schedules, streaks, volume, records, suggested weights, levels, injuries, recovery, goals, seasons, sets per muscle, countdown, workout search, chart ranges |
| `data/db/` | 31 tables, queries, schema version 8 |
| `data/repo/` | Activities, library, programs, presets, workouts, body measurements and injuries, time off, goals, season tests, recovery plans, daily quotes |
| `data/transfer/` | Backup, library import and export, CSV |
| `ui/` | Screens, grouped by tab |
| `widget/` | Both widgets and their settings screen |
| `system/` | Midnight, rest and evening alarms, and the countdown with its sounds and voice |

## Decisions

- **Days are local dates.** A record stores the date and the time zone it was made in. Travel and clock changes never move it.
- **Schedules have a start date.** Editing one adds a row from today, so past days keep the schedule they had.
- **Logged workouts are copies** of the template. Later edits do not change history.
- **Weights keep the number and unit you typed.** Conversion happens only for display and totals.
- **Each change to a workout is saved at once**, so a killed process loses nothing.
- **Alarms.** The midnight alarm is exact but does not wake the phone. Widgets also refresh after a restart, a time or zone change, an update, and about every 30 minutes. A tap on a widget still showing yesterday only refreshes it.
- **`USE_EXACT_ALARM`** is there for the rest timer. Google Play restricts it, which matters only if the app is ever published there.
- **WorkManager** comes with Glance. It adds the `WAKE_LOCK`, `ACCESS_NETWORK_STATE` and `FOREGROUND_SERVICE` permissions. None of them gives internet access.

- **Suggested weights are not stored.** They are worked out from logged workouts each time. Only the step per exercise is saved. When a workout ends, the number of planned sets per rep target is kept, because unfinished sets are dropped.
- **Archiving keeps the schedule.** An archived activity has an empty list of dates, next to the weekdays and season it had, so it can be restored.

- **Levels never change a saved workout.** `TemplatePlan.at(level)` makes an adjusted copy when a daily is shown or started. It applies only to workouts in the "Daily" category.
- **Easier workouts are marked** in `workout_sessions.easy`. Suggested weights and "last time" leave them out.
- **Streak freezes and injury holds are not stored.** They are worked out from the days each time, so correcting a past day also corrects them.

- **The walkthrough shows once**, on an install with no data. `Settings.welcomed` records that. Its practice rows save nothing.
- **Edits to a set run one at a time on the saved row.** A screen passes the change, never its own copy of the set, which may be older.
- **Undo** is a message with a way back. A repository puts the saved row or the saved plan changes back as they were.
- **The countdown runs in the app, not in the screen.** It keeps going when you look at another screen, and checks off each set through the repository.
- **Goals, seasons and recovery progress are not stored.** Only the goal, the two tests and the plan are. The rest is worked out from the workouts and the checklist.
- **What belongs to one phone stays out of backups:** the last backup date, the dailies being run, and questions you answered "not yet".

- **Quotes ship with the app** in `assets/forge_quotes.json`, which is shown as written. The database holds only which quotes each day had, and the favorites, by id. So an id must never change or be reused.
- **The quote for a day is saved on the first look.** It is the first one in the file that was never shown, or else the one shown longest ago. Quotes you page to are saved the same way, after it, so they do not come back as a later quote of the day.

- **The logo** is cut from one source picture by `scripts/make-logo.py` into the launcher icon, its one-color version, the small mark and the full badge.

## How numbers are worked out

| Number | Rule |
|---|---|
| Completion | Scheduled items done, divided by scheduled items. Skipped counts as not done. Progress counts today only once it is complete. |
| Streak | Complete days in a row. Days with nothing scheduled are ignored. An unfinished today does not break it. A day covered by a freeze keeps the streak without adding to it. |
| Streak during an active injury | A missed day from the start date up to the healed date changes nothing and uses no freeze. Complete days still count. |
| Time off | Works like an active injury, from its first day until the day you come back. |
| Minimum day | When the chosen activity is done, a missed day changes nothing and uses no freeze. It adds nothing either. |
| Level-up question | Every daily on the last 7 days with dailies was finished in full at the current level. "Not yet" waits 14 days. |
| Short on time | Sets go first, from the exercise with the most, down to two. Then the last exercises go. Warm-ups stay. |
| Goal | The best set since you began logging, without warm-ups. For body weight, the last entry. |
| Season | Done days divided by scheduled days, from the first day to the last. An unfinished today is left out. |
| Sets per muscle | One for the main muscle and a half for each other muscle, over 7 days. Warm-ups are left out. |
| Recovery step | Its workout finished without a painful set, as often as the step asks, once a day at most. |
| Streak freeze | 7 complete days in a row earn one, up to 2. Days with nothing scheduled do not count or break the week. |
| Level | On and off times only where they are equal in the plan: 30 and 30 becomes 20 and 40, or 40 and 20. Other dailies: about 60% for beginner, 125% for advanced, rounded to 5 from 20 up. |
| Easier workout | A daily goes one level down. At beginner, and for other workouts, about two thirds of the sets. Weights about 20% lighter. Three different days within 7 days brings up the question. |
| Active injury | Exercises that work the area start as skipped. Done anyway: about 20% lighter once, then no higher. Areas are matched by muscle and by words in the name, in `Area`. |
| Past injury | The first workout after it healed is about 20% lighter. Then half steps, and down after 2 misses. Entries that start and heal on the same day only give the smaller steps. |
| Age | From 50: half steps, and down after 2 misses. First weights are 1% lower for each year over 40. |
| First weight with no record | Barbell bench, squat, deadlift, Romanian deadlift, overhead press and row: a low share of body weight for the level (`Body.firstWeight`), less 10%. Never with an active injury or under 18. |
| Volume | Weight × reps for weighted sets. Warm-ups are left out. Per-side sets are not doubled. |
| Estimated 1-rep max | Epley: weight × (1 + reps / 30), for sets of 1 to 10 reps. Always labeled as an estimate. |
| Record | Beats an earlier result. The first result sets the mark and is not called a record in History. |
| Suggested weight | Each rep target is judged on its own. All reps done: one step up. In a range, the weight goes up once every set reaches the top. Reps or sets missed: same weight. Missed 3 workouts in a row at one weight: down about 10%. More than 7 sets counts as volume work and is kept apart. |
| Weight step | 5 lb (2.5 kg). Barbell squats and deadlifts 10 lb (5 kg). Can be changed for each exercise. |
| First weight for a new rep target | 95% of what the Epley estimate gives for the top of the range, rounded down. Only up to 12 reps, and never for pull-up or dip bars. Always labeled as an estimate. |
| Warm-up | The empty bar, then about 50%, 70% and 86% of the working weight. |
| Workout length | 3 seconds per rep (2 above 30 reps), plus rest, plus a minute between exercises. Shown as "about". |
