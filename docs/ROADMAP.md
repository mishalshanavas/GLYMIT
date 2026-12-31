# GLYMIT feature ideas

Original proposals. Version 0.7 implements items 1, 2, 3, 5, 6, 7 and 9 with details in README.md. Remaining mode now applies to the strip too. Items 12 and 15 were removed to simplify Settings. Keep the main screen focused on one value and its reset time. Put optional controls under Settings.

## First three

1. **Battery saver.** Offer a mode that checks orientation only while the screen is on or during a short window after locking. Keep continuous locked monitoring as a separate choice. Compare overnight drain on the same Phone (2a) under both settings.
2. **Usage alerts.** Let people pick thresholds such as 80% and 95%. Send one discreet alert per threshold per window. A refresh, reconnect or restart should never repeat it.
3. **Automatic window selection.** Offer an option that displays the higher of the two used percentages. Show which allowance is active in the tile. Skip expired or missing readings, and leave both manual choices available.

## More ways to check usage

4. **A monochrome home-screen widget.** Show both windows, the next reset, and the time of the last successful reading. Reuse the existing readings to avoid extra network requests.
5. **Exact reset time.** Tap “Resets in 2h” to see the local date and time, accounting for time-zone changes.
6. **Accurate tab names.** Label a five-hour allowance “5h” and reserve “Daily” for a real 24-hour window. Keep tab widths stable as new readings arrive.
7. **Used or remaining.** Let the number on screen show remaining capacity. Keep the rear strip tied to usage so zero use always stays dark.
8. **Live tile percentage.** Show the selected allowance and usage in Quick Settings. Hide the number while locked unless explicitly allowed.
9. **Quota reset alert.** Notify only after a new reading confirms the allowance has reset, even if the predicted reset time passed while offline.

## More control over the lights

10. **Quiet hours.** Suspend the lights and CPU wake lock on a schedule, including periods crossing midnight.
11. **Timed display.** Show the strip for 5, 15 or 30 seconds per flip. Rearm only after lifting. Leave Android’s lock and screen timeout untouched.
12. **Pocket protection.** Combine orientation and motion stability to ignore brief flips while walking. Test flat surfaces separately because a face-down desk can also block the proximity sensor.
13. **Pause for one hour.** Add a temporary pause to the monitoring notification. A deliberate Off choice should cancel any automatic resume.

## Reliability and privacy

14. **Connection status.** Show when the last request succeeded, whether monitoring is running, and the next allowed retry time. Keep account identifiers and tokens out of the status screen.
15. **Local history.** Offer an opt-in seven-day chart stored only on the phone. Mark gaps and resets explicitly, never infer token counts, and clear history on sign-out.
16. **Multiple accounts.** Implemented in Settings. Switch between personal and work sessions with separate encrypted storage. GLYMIT clears the old account’s lights and cached reading before switching.
