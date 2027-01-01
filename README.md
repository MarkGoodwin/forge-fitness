# Forge

A workout and daily habit tracker for one person, on one Android phone. It works offline, has no account, and has no internet permission.

Needs Android 16 or later. Built and tested on an Android 17 emulator with a Pixel 10 sized screen.

## Install

Download `forge-1.0.apk` from the [latest release](https://github.com/MarkGoodwin/forge-fitness/releases/latest). It is an Android app. It does not run on an iPhone.

**With a cable**

1. On the computer, install Google's [Android platform tools](https://developer.android.com/tools/releases/platform-tools). They include `adb`.
2. On the phone: Settings > About phone, tap Build number seven times.
3. Settings > System > Developer options, turn on USB debugging.
4. Connect the phone and accept the prompt on its screen.
5. In the folder with the download, run `adb install -r forge-1.0.apk`

**Without a cable**

Open the release page on the phone, download the APK and open it. Android asks you to allow installs from that app. Google is also adding developer verification for apps installed this way. Where it applies, it needs a one-time setup that includes a 24-hour wait. Installs over a cable are not affected. Details: https://developer.android.com/developer-verification/guides/faq

## First start

A new install opens with a short walkthrough. Skip it on any page. To see it again: Settings > How to use Forge.

## Colors and reminders

Settings has five colors, one-handed mode, the countdown voice and the evening reminder. The reminder is off until you turn it on. It comes only when something on your list is still open.

## Daily quote

Today shows one quote a day. Swipe it or use the arrows to read more. Tap the name to open its source in the browser. The star keeps a quote, and the clock button lists past quotes and favorites.

## Widgets

1. In Forge: Settings > Widgets, then choose 2 × 2 or 3 × 3. You can also add them from the home screen's widget list.
2. To choose and order activities, touch and hold the widget, then tap Settings. Each widget keeps its own choices.
3. Drag the handles to resize. More rows appear when there is room.

A tap on a row checks it off, or adds one step to a counted activity. Widgets start a new day at midnight. If the phone is asleep then, they update when it wakes.

## Import workouts

Settings > Backup, restore, import and export > Import a library file. You see every workout, with anything unclear marked for review, before it is added. The format is in [IMPORT_SCHEMA.md](IMPORT_SCHEMA.md), with a working file in `docs/example-library.json`.

## Back up and restore

- **Save a backup** writes everything to one JSON file where you choose, including Google Drive if it is installed.
- **Restore** replaces everything on the phone. It first saves a copy of the current data, which "Undo the last restore" brings back.
- Widget choices are not in the backup, because they belong to one phone.
- Forge reminds you on Today when the last backup is a week old. You can turn that off in Settings.
- Android's automatic cloud backup is off for this app. **If you lose the phone without a saved backup, the data is gone.**

## Update without losing data

Install the newer APK over the old one with the same `adb install -r` command. Do not uninstall first: that deletes your data. Updates only install if they are signed with the same key.

## Build

Needs JDK 21 and the Android SDK (platform 37.2, build tools 36).

    scripts/check.sh                          # unit tests and debug build
    scripts/check.sh :app:assembleRelease     # release build, unsigned unless you set up a key
    scripts/device-tests.sh                   # tests on the emulator; erases the debug app's data

To rename the app, change `forge.appName` in `gradle.properties`.
