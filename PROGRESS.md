# Progress

As of January 1, 2027, version 1.1. It adds the daily quote and has version code 10.

## Left to do

1. **Use it for a real workout on the Pixel 10.** The checks were done on an emulator.
2. **Store a second copy of the signing key.** Without it, nobody who has Forge installed can get an update: they would have to back up, uninstall and install again. The Drive connection can only upload a file by passing its contents through the chat, so this is done by hand.

Ideas for what to build next are ranked in [REVIEW.md](REVIEW.md).

## The library file

The library is a private file and is not in this repository. Keep its workout and activity keys the same when you change it, so an import updates what is there. `docs/example-library.json` shows the format.

## The quotes

`app/src/main/assets/forge_quotes.json` holds 150 quotes, and 95 of them are from the NIV Bible. On January 1, 2027 all 95 were compared with the text on Bible Gateway, and the words matched. The `source_status` field in the file still says they are unchecked, because the file is kept as it was supplied.

Still to do: read the terms at https://www.biblica.com/permissions/. The copyright notice is at the end of the Quotes screen. Its wording was not checked against that page.

## Known limits

- An injury left active holds the streak for as long as it is open. The line on Today is the reminder to mark it healed.
- The level shares, the first weights and the list of what loads each body part are rules of thumb.
- Backups are manual. Today reminds you once a week, and that can be turned off.
- If Android freezes the app during a countdown, the countdown pauses. It does not check off sets on its own later.
- "Short on time" keeps at least 8 sets of weighted volume work, such as 10 sets of 10, so some workouts have no 15 minute version.
- Body measurements are in the JSON backup but not in the CSV exports.
- The 3 × 3 widget's picture in the widget list did not show on the emulator. The widget itself works. Android limits how often apps can set these pictures, which may be the cause. This is not confirmed.
- TalkBack was not tried by ear. Labels and touch sizes are checked by a test on the four main tabs.
