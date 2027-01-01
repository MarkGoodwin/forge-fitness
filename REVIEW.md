# Reviews of Forge, January 1, 2027

**In short:** everything found in three reviews is fixed in 1.0. The review of 1.4.0 left six problems open after 1.5.0. Two reviews of the new code for 1.0 then found 24 more, before release. Two pairs were the same problem, so there were 22.

All of them were found by reading the code. Those marked "test" also have an automated test.

## Fixed in the new code before 1.0

| Problem | Checked by |
|---|---|
| The countdown saved weighted sets without their weight | Test |
| The countdown kept checking off sets after "That hurt", a swap or a skip | Test for skipped exercises |
| "Next" could finish a daily that still had open sets | Code only |
| A run of dailies got stuck on one that an injury skipped completely | Test |
| A shortened 10 × 10 workout used the wrong weight history | Test |
| A set that hurt in an easier workout did not hold the next weight | Test |
| The rest in a countdown used the exercise's own time instead of the interval | Test |
| A season you turned off kept counting, and asked for a test | Test |
| The big one-handed button disappeared after you opened a finished exercise | Code only |
| "The set is marked" was shown when no set was marked | Code only |
| Turning the phone emptied the goal form | Code only |
| Turning the phone dropped new substitutes from the exercise form | Code only |
| The undo message covered the main button of the next screen | Code only |
| "Short on time" offered lengths it could not reach | Code only |
| Correcting a past workout did not update whether it was done in full | Test |
| Swapping a finished exercise added one without sets | Test |
| "Go" was said after the last set | Test for the rest timer |
| The last spoken word could be cut off | Code only |
| Time off could not be set on a finished day | Code only |
| The card for a season test could not be closed | Code only |
| The mark for a minimum day was hard to see | Code only |
| The question about the next level promised more than it checked | Text changed |

## Fixed since 1.5.0

1. A tap on a counted activity erased its amount. There is an undo now.
2. Moving a workout replaced the one on the next day.
3. A program with a fixed length ended without a message, and its preset could not start it again.
4. Editing an archived activity put it back on the schedule.
5. Going back from an editor dropped your changes without asking.
6. An imported exercise could lose a substitute.

## Fixed in 1.5.0

| Problem | Checked by |
|---|---|
| A rep range saved backwards could crash the workout and keep it from opening | Test |
| Fast typing in a set lost digits or saved the suggestion | Test |
| Resume did not restart a paused workout | Test |
| Another finished workout hid the planned one | Test |
| Today reopened on an old date, and future days could be checked off | Test |
| "8,000" was read as 8 | Test |
| Interval timing was missing from the live workout | Test |
| A quick second tap on Back could leave an empty screen | Code only |
| A rest day said the streak was safe when it was not | Code only |

## Ideas that are not built

1. **Close a forgotten workout.** If one is still running hours later, offer to end it at the last set you checked.
2. **Body measurements in the CSV export.** They are only in the JSON backup now.
