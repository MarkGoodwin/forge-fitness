# Forge design system

Forge is used in two situations: one-handed between sets, and for two seconds on the home screen. Every rule here serves one of those.

Code: `app/src/main/java/dev/forge/fitness/ui/theme/`.

## Principles

1. **Numbers lead.** The figure is the largest thing in its area. Its label is small and sits below or beside it.
2. **Flat lists, not stacked cards.** Rows sit on the background and are separated by space or a hairline. A raised surface means "this is live": the active workout bar, the rest timer, a sheet.
3. **The accent color means progress or the main action.** One filled accent button per screen. It is never decoration.
4. **Status is never color alone.** Each state has its own shape.
5. **One tap to record.** Completing a set or an activity never needs a second screen.

## Color

The user picks one of five accents. Purple is the default, to match the logo. Each accent has its own steps for the dark and light theme, and the grays lean slightly toward it. Amber and red are not offered, because they mean "partly done" and "error". The table shows purple.

| Token | Dark | Light | Use |
|---|---|---|---|
| background | `#0F0E12` | `#F8F6FB` | Screen |
| surface | `#17151C` | `#FFFFFF` | Navigation bar, sheets |
| surfaceHigh | `#231F2B` | `#ECE7F3` | Inputs, live areas, chips |
| text | `#F3F0F7` | `#19161F` | Main text |
| textMuted | `#ABA5B6` | `#58525F` | Labels, supporting text |
| line | `#322D3B` | `#DAD4E3` | Hairlines, empty tracks |
| accent | `#C39BFF` | `#6A2FB5` | Progress, main action |
| onAccent | `#1C0B36` | `#FFFFFF` | Text on the accent |
| amber | `#E3B25B` | `#855800` | Partial, warnings |
| error | `#F2A097` | `#A5281D` | Destructive actions |
| chart | `#9A6CE0` | `#6A2FB5` | Chart lines and bars |

| Accent | Dark | Light |
|---|---|---|
| Purple | `#C39BFF` | `#6A2FB5` |
| Lime | `#B7D36B` | `#4C6512` |
| Blue | `#8DBBFF` | `#1F57AE` |
| Teal | `#6DD5C3` | `#0A6157` |
| Pink | `#FF9BCB` | `#9E2264` |

`ContrastTest` checks that text pairs reach 4.5:1 and chart marks 3:1 in both themes, for every accent.

## Type

The system sans, so nothing is downloaded and the user's font settings apply. All numbers use tabular figures so they do not jump while changing.

| Style | Size / weight | Use |
|---|---|---|
| displayLarge | 64 / 600 | The one key figure on a screen |
| displaySmall | 36 / 600 | Rest timer, summary figures |
| headlineSmall | 24 / 600 | Screen titles |
| titleMedium | 17 / 600 | Row titles, section titles |
| bodyLarge | 16 / 400 | Text and inputs |
| bodyMedium | 14 / 400 | Supporting text |
| labelMedium | 13 / 500 | Labels, in sentence case |

## Space and shape

- Spacing steps: 4, 8, 12, 16, 24, 32 dp. Screen edge: 20 dp.
- Touch targets: 48 dp minimum, 56 dp for set completion.
- Corners: 6 dp for set cells and bars, 14 dp for buttons and inputs, 24 dp for sheets.

## Status shapes

| State | Shape | Text |
|---|---|---|
| Done | Filled accent square with a tick | "Done" |
| Partial | Amber outline filled part-way | "3 of 8 glasses" |
| Skipped | Muted square with a dash | "Skipped" |
| Not done | Empty outline | None, or the target |
| Not scheduled | No box; listed separately | "Not scheduled" |

Rest days show the word "Rest" and are never drawn as a miss.

## Logo

The small mark is in Today's header. The full badge is on the welcome page and at the bottom of Settings. Both keep their own dark tile in the light theme.

## Interaction

- Tap a checkbox to complete; tap again to undo. Tap the row text for details.
- Completing a set starts the rest timer. The timer sits at the bottom, in thumb reach.
- Haptics: one short confirm when a set or activity is completed. Can be turned off.
- Motion: 150–200 ms, on state changes only. System "remove animations" is respected.
- A change to the checklist or the plan shows "Undo" for a few seconds.
- One-handed mode puts one button at least 96 dp tall at the bottom, for the next set.
- Today asks one question at a time, below the checklist.
- The daily quote has a card on Today, under the score. Its attribution is a link, marked with an icon as well as the accent color.
- Leaving an editor asks first, only when something changed.
- Deleting history asks first and names what will be deleted.
- Empty screens say what will appear there and offer the action that fills them.

## Lists and programs

- A list with more than 6 workouts is shown in groups that start closed. The current program's group starts open. Searching or filtering opens them all.
- Dailies always have a group of their own.
- A page that shows something has the actions on it: start, pause, stop, edit, delete. An editor only saves. Saving something new leads to its page, where the next step is.

## Widgets

- Same colors and status shapes as the app, following the system light or dark setting.
- Layout depends on the size the launcher reports, not on grid cells.
- Rows are at least 48 dp tall. When activities do not fit, the last line reads "+3 more".
- An activity can have a separate widget label, for anything private.

## Charts

- One series and one axis per chart. No legend; the title says what is shown.
- Bars start at zero, are at most 24 dp wide and have rounded tops. Lines are 2 dp.
- The newest value is printed above the chart. Touch or drag to read another.
- Every chart has a table view and a spoken summary.
- The calendar uses one color from weak to strong. Each day can be tapped and is at least 48 dp tall.
