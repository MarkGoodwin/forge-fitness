# Working on Forge

Native Android app: Kotlin, Compose, Room, Glance. One `app` module. Read ARCHITECTURE.md before changing data code and DESIGN.md before changing screens.

## Rules

- No internet permission, analytics or accounts.
- Only repositories write to the database. Widgets, receivers and screens all call them.
- Dates are ISO local-date text. Never work out a day from a timestamp.
- Logged workouts are copies. Editing a template or exercise must not change history.
- Changing an entity means: raise the version in `ForgeDatabase`, write a migration, commit the new schema JSON, add a case to `MigrationTest`. Never use a destructive fallback.
- `forge-backup` and `forge-library` are versioned formats. Old files must keep working. Keep IMPORT_SCHEMA.md in step.
- Use `rememberMainScope()` for work that navigates afterwards.
- `/sources/` holds private files. It is ignored by Git and must stay that way.
- Never print or commit anything from `~/.forge-signing/`.

## Commands

- `scripts/check.sh` runs unit tests and a debug build. Pass Gradle tasks to run something else.
- `scripts/device-tests.sh [Class#method]` runs device tests on `emulator-5554`. It erases the debug app's data.
- `scripts/ui.sh` taps and takes screenshots on the emulator.
- Sample data, debug builds only: `adb shell am broadcast -a dev.forge.fitness.SAMPLE_DATA -n dev.forge.fitness.debug/dev.forge.fitness.SampleDataReceiver`

## Skills in `.claude/skills/`

| Skill | From | Used for |
|---|---|---|
| glance-canonical-layouts, glance-appwidget-updates-and-memory | google `android/skills` at `c3391a1` | Widget layout and refresh |
| edge-to-edge | same | System bar insets |
| testing-setup | same | Test structure. Its Hilt, JaCoCo and Dropshots steps were not followed. |
| compose-expert | `aldefy/compose-skill` at `6e838c0` | Compose state and performance. Its bundled source copies were removed. |

Not used: wshobson's Android skill (its version pairing was wrong) and humanshell's (no license).
