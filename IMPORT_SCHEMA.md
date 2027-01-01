# Library file format, version 3

A JSON file with workouts, programs and daily activities. A complete example: `docs/example-library.json`. The code is `data/transfer/LibraryImport.kt`.

## Top level

| Field | Notes |
|---|---|
| `format` | Must be `"forge-library"` |
| `version` | `3`. Older files still work. Version 1 has no presets or weight steps, and version 2 has no recovery plans. |
| `title`, `sources[]` | A source has `id`, `title` and optional `url` |
| `exercises[]`, `workouts[]`, `programs[]`, `activities[]`, `presets[]`, `recovery[]` | Each entry needs a unique `key` within its list |

Keys must stay the same between versions of a file. They are how the app recognizes something it has already imported.

## Exercise

`key`, `name`, `primaryMuscle` are required. Optional: `secondaryMuscles`, `equipment`, `category`, `perSide`, `restSec`, `instructions` (how to do it), `step` and `stepUnit` (weight to add when every rep is done), `notes`, `substitutes` (exercise keys), and `tracking`: `WEIGHT_REPS` (default), `REPS`, `DURATION`, `WEIGHT_DURATION` or `DISTANCE`.

## Workout

`key`, `name`, `blocks[]` are required. Optional: `category`, `notes`, `source` (`id`, `location`), `review[]`.

- **Block:** `exercises[]`, and optionally `type` (`STRAIGHT`, `SUPERSET`, `CIRCUIT`, `INTERVAL`), `label`, `rounds`, `workSec`, `restSec`, `intervalSec` (start a set every N seconds), `timeCapSec`, `notes`.
- **Exercise in a block:** `exercise` (a key), `sets[]`, `restSec`, `notes`, `progression`.
- **Set:** `count` (1 to 50), `type` (`WARMUP`, `WORKING`, `DROP`), `repMin`, `repMax`, `toFailure`, `durationSec`, `distanceM`, `weight`, `unit` (`LB`, `KG`), `rpe` (1 to 10).

A set's `weight` is a starting weight. Once there is a record for that rep target, the app suggests the weight.

With `rounds` and a single set, the set is repeated for each round. `restSec: 0` turns the rest timer off. Leave out anything the source does not say, and describe it in `review`.

## Program

`key`, `name`, `days[]` are required. `mode` is `WEEKLY` (exactly 7 days, Monday first) or `ROTATING`. `lengthDays` is optional. A day has `workout` (a key) or is a rest day.

## Activity

`key`, `name` are required. Optional: `description`, `category`, `icon`, `tracking` (`BOOLEAN`, `COUNTER`, `DURATION`, `NUMERIC`), `unit`, `target`, `increment`, `days` (1 is Monday, 7 is Sunday), `widgetLabel` (shown on widgets instead of the name), `review`, `selectedByDefault`, `workouts` (workout keys), `seasonDays`.

With `seasonDays`, the activity counts its days and stops being scheduled after that many. The count starts on the day the activity was added.

Finishing any workout in `workouts` completes the activity. The first one can be started from the checklist. Those workouts are added together with the activity.

## Preset

`key`, `name`, and a `program` (a key), `activities` (up to 3 keys) or both. Optional: `description`. Adding a preset also adds its program and activities. Nothing is switched on, and new activities stay off the checklist until the preset is switched on.

## Recovery plan

Light work for an injury, in steps. `key`, `name`, `area` and `stages[]` are required. Optional: `notes`.

- **Area:** `NECK`, `SHOULDER`, `ELBOW`, `WRIST`, `CHEST`, `UPPER_BACK`, `LOWER_BACK`, `CORE`, `HIP`, `KNEE` or `ANKLE`.
- **Stage:** `workout` (a key), `sessions` (how many times to do it without pain before the next step, 1 to 100, normally 3), `notes`.

Adding a plan also adds its workouts. Nobody follows it until it is chosen on an injury.

## What import does

- A file with any error is refused as a whole, and the errors are listed.
- Nothing is added until you confirm. Then everything you chose is added, or nothing is.
- An exercise you already have, matched by name, is reused and not changed. The one exception is how-to text, which is filled in where there is none.
- Importing the same file again adds nothing. An entry that changed is shown as different and is replaced only if you select it.
- Logged workouts are never changed.
- `review` notes are kept in the workout's or program's notes.
