# Alarmoment

Set an alarm or follow a calendar. When the alarm rings, solve a short challenge to turn it off. Personal alarms work offline on Android 9 and later, without an account.

<table>
<tr><td width="33%"><img src="docs/screenshots/rule.png" alt="Review shows the proposed alert 15 minutes before the event starts"></td><td width="33%"><img src="docs/screenshots/alarm.png" alt="Android confirmed the alarm 15 minutes before the event"></td><td width="33%"><img src="docs/screenshots/phrase.png" alt="The full screen alarm asks for the phrase I am awake"></td></tr>
<tr><td>Review ring times</td><td>See what Android scheduled</td><td>Finish the challenge</td></tr>
</table>

These Android screenshots use a fictitious calendar and a separate sound test. The sunrise and clock mark are included with the app.

[Download the Android beta](https://github.com/Shigakuresama/BridgeAlarm-Public/releases/tag/v0.5.0-beta10-alarmoment.1) · [Help](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/) · [Privacy](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/privacy) · [Delete an account](https://br-rapid-leaf-ave5rh62-alarmoment.compute.c-11.us-east-1.aws.neon.tech/delete-account)

The preview installs alongside Bridge Alarm and the Google Play app. Each keeps its own alarms. Check your previous installation before scheduling the same wake-up twice.

## Try one alarm

1. Tap **Set up alarms** on the [welcome screen](docs/screenshots/guide.png). The guide explains exact timing, alerts and lock screen access as needed. To come back later, open **Settings → Alarm setup**.
2. Choose **Set a personal alarm**. Save a time and look for **Scheduled on this phone**. Only alarms accepted by Android get the main countdown. An earlier alarm that needs attention appears above it.
3. Test with **Settings → Alarm setup → Test in 2 minutes** and lock the screen. Check the sound, complete the phrase and tell the app whether you heard it. Cancel from Alarms at any time before it rings. **Practice silently** runs a challenge without scheduling an alarm.

Check volume, Do Not Disturb and battery restrictions on your phone before relying on an alarm. A powered-off or force-stopped phone cannot ring.

## Try a calendar

Choose **Use my calendar** to allow read access. Select a synced Google calendar, review the actual ring times and confirm. For a calendar named *Studio* with the prefix *Focus*, try this request in Gemini.

> In Google Calendar, create an event called “Focus Wake up” on my calendar “Studio” tomorrow at 8 AM.

Open **Calendars → Test a Gemini request**, choose the calendar and event, then check the title and the time Android accepted. With a 15-minute lead the alarm is at 7:45. If the event arrives after 7:45 but before 8:00, Alarmoment can ring at 8:00 instead. A voice assistant's reply alone cannot confirm an alarm. Alarmoment never edits events.

## Availability

| Feature | What you need |
| --- | --- |
| Personal alarms, challenges and in-app reminders | Android 9 or later. Alarm delivery works offline after scheduling. |
| Calendar rules | A synced Google calendar on the phone and optional read permission. The Play configuration supports one connected calendar. |
| Two-person groups and friend codes | Two adults, two phones, separate accounts and internet access. The connected beta includes the service address. Both people must agree. |
| Google sign-in for Groups | Pending Google client setup. Use a username and password for now. Calendar access is separate. |
| iPhone | The earlier Bridge Alarm source pilot remains separate. This revision covers Android. |

This branch builds on [Bridge Alarm Beta 10](docs/releases/0.5.0-beta10.md). The older release predates this redesign. The Alarmoment Play package has separate storage. Existing alarms do not transfer between package IDs. A build without a configured service explains sharing before anyone enters account details.

Children, teens and anyone who skips the age question can use personal alarms, practice and local calendar rules. Their phone stays disconnected from Groups. The date is checked and discarded on the phone. Before lending a signed-in phone to a child, turn off Groups in Settings.

For a shared alarm, wait for **Scheduled on both**. For a friend check-in, only the requesting phone rings. The helper accepts first and can share a one-use six-digit code when the alarm is due. A backup challenge and a safety stop remain available.

[Build and test](CONTRIBUTING.md) · [Verify the Android journeys](docs/verification.md) · [How the screens fit together](docs/Android-workflow.md) · [Hosted sharing and Google](server/README.md) · [Play checklist](docs/play-release.md) · [Review coverage](docs/review-status.md)

Please use the **Missed alarm** issue form for delivery problems. Leave out calendar titles, names, exact phrases, account details and codes.
