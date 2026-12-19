# Features (current build)

Settings includes Debug below Privacy Policy. It provides local timestamped event
logs, current settings/permission snapshots, confirmed Share and Clear actions,
and a seven-day/10 MB rolling limit. API responses and usernames are excluded.
No automatic report upload is configured. See [Debug diagnostics](diagnostics.md).

## Contest and activity reminders

- **Contests** shows available schedules for LeetCode, AtCoder, Codeforces, and CodeChef regardless of reminder settings.
- Each enabled provider refreshes independently in the background. Contest reminders use exact alarms with permission and inexact alarms plus queued work otherwise. Recently discovered contests can receive the latest missed alert if they have yet to start.
- A queued alert verifies the current contest ID, start time, and settings. Simultaneous contests use separate notifications.
- LeetCode activity reminders use the current validated account. The platform switch is stored separately from account validation.

## Countdown reminders

- Today prioritizes the missing-permissions warning. Once notification and
  exact-alarm access are granted, an empty LeetCode username shows a matching
  **LeetCode username needed** warning. **Add username** opens the same username
  dialog as Settings over Today, without changing tabs. Saving updates the stored
  username and removes the warning; Cancel leaves it available.
- Username saves first check the public profile. A confirmed missing profile keeps
  the dialog open and preserves the current account and cache. An unavailable
  server allows a pending save. Account changes clear the old LeetCode history,
  completion markers, reminder state, and displayed cache, then enqueue a fresh
  check. Pending profiles are validated by durable, network-constrained work with
  retries after connectivity returns. Confirmed invalid profiles disable checks
  and post a single **LeetCode username not valid** notification. Notifications
  require Android notification access. Account revisions prevent late validation
  results from changing a newer account. Settings displays pending/invalid status.
- Submission access is checked separately by background work **after** a username
  is saved; it never blocks username entry. Username validity and Settings'
  connection test continue to check account existence only. Restricted or empty
  submission history shows **LeetCode submission history unavailable** at the top of Today,
  in the same warning area as device permissions (permission warnings take priority).
  **Open LeetCode privacy** targets `https://leetcode.com/profile/privacy/` in the
  installed LeetCode app when it handles that link, with a web fallback when the
  app is absent or cannot open the destination. Returning to Today rechecks access
  and clears the warning once submissions are visible. No privacy notification is
  posted. Empty history is ambiguous: users are guided to review LeetCode privacy
  settings, or make their first accepted submission if the account is
  new. It does not prevent saving the username. Daily checks treat empty or malformed
  history as unknown instead of incorrectly sending an incomplete-challenge reminder.
  Temporary server failures remain retryable and preserve the last access result.
- **Direct Solve Daily** opens the official LeetCode Android app when available,
  passing today's challenge link if the app supports it. Otherwise it opens the
  app's main screen. If the app is unavailable, the challenge opens on the website.
- Three stages before LeetCode's 00:00 UTC reset, defaulting to 6, 3, and 1 hours.
- **Edit** opens the Daily POTD reminder schedule. Choose preset or custom
  offsets before the UTC reset and select **Save reminders** to re-arm them.
  Existing hour-based settings retain their original times.
- AlarmManager schedules the stages, using exact alarms when permitted and an
  inexact fallback otherwise. The receiver queues a WorkManager reminder check.
- Each stage fetches status. Confirmed unsolved challenges produce a notification
  opening the problem in a browser; solved challenges stay silent. Once solved,
  a durable account/day marker suppresses all further daily checks (including
  manual refresh and sync-on-open), notifications, and retries until UTC midnight.
  The existing cache remains visible. Changing account uses that account's own marker.
- Vibration Pulse controls vibration for all three stages, test notifications,
  and connection-failure notices. Off disables their vibration; on uses the same
  pulse for each. The first stage stays soundless (default importance with vibration,
  low importance without); later stages use high importance. Android channel settings apply.
- Durable delivery state prevents duplicate delivery. Workers recheck the day,
  settings signature, delivery state, and stage cutoff after fetching.

## Failures and retries

- One connection/API failure notice per continuous outage, shared across tiers
  and retries. A successful status fetch ends the outage and clears the notice.
- Retries run approximately every 10 minutes. For the first two stages, they stop
  30 minutes before the next stage. Earlier-stage work cannot deliver after its cutoff.
- The final stage allows three retries after the initial failed attempt; all
  attempts are bounded by the end of the UTC platform day.
- Failed checks preserve previously known same-day status/details where possible.
  Unknown results do not produce an ordinary unsolved reminder.

## Cache and silent refresh

- Today loads the latest cached row for the current UTC day and username.
- **Check now** fetches immediately. Manual checks update status without sending
  an ordinary scheduled reminder.
- **Sync when app opens** is enabled by default and refreshes on activity start.
- Background sync uses WorkManager at 15, 30, or 60 minutes (default 15), with a
  connected-network constraint. Actual execution times are controlled by Android.
- A separate silent UTC-midnight refresh re-arms daily. If no status or question
  details are obtained, it allows up to six retries at approximately 30-minute intervals.
- The most recent cached streak can be reused across days for the same username.

## Screens and settings

- **Today:** challenge/status card, challenge details and browser action, streak,
  countdown, manual check, last-checked time, and a persistent warning while
  notification or exact-alarm access is missing.
  When activity reminders are enabled, the LeetCode streaks card shows Daily
  POTD and Activity counts side by side. When contest reminders are enabled,
  Today lists every contest starting on the current local date for enabled contest
  platforms, and labels unavailable feeds without hiding available contests.
- **Contests** groups live and upcoming events by local date. Platform filters persist across visits. Returning to the tab refreshes feeds older than 15 minutes and retries unavailable feeds.
- **Home-screen widget** shows all providers. The header opens Contests, the refresh button checks the feeds (it ripples on tap and shows a spinner with "Refreshing…" until the check finishes), and each row opens a contest page. The timestamp reflects the oldest available feed. A failed or hour-old feed marks the schedule as saved. Android may delay background updates.
- **Platforms:** enable LeetCode and configure separate schedules for Daily POTD,
  activity streak, and contest reminders.
- **Settings:** LeetCode username and public-profile connection test; daily reminder
  enable switch and schedule shortcut, display-timezone selector, haptics, Alarm Settings, System / 12 hr / 24 hr selector first under Others, sync interval
  and sync-on-open toggle; actions for missing notification/exact-alarm access
  and battery exemption (the Permissions module hides when all are granted);
  test notification; local-data deletion; version and privacy link.
- Battery approval uses Android's native dialog after the native permission requests. Later opens
  show one reminder while the exemption is missing, until granted or suppressed
  with “Don't show again”. See [Battery reminder prompts](battery-reminder-prompts.md).
- Settings switches save automatically; reminder-time drafts require Save. Changing username or reminder times re-arms reminders;
  disabling reminders cancels reminder work/retries. Silent sync is separate.
- Local-data deletion resets preferences/history and notification/delivery/alarm
  state, cancels countdown work, and restores the default periodic sync interval.
  It does not change the LeetCode account or replay first-install permission requests.
- The former LeetCode detail screen and navigation entry have been removed.

## Time display

Settings displays reminder times in the selected zone (UTC by default). Today
shows the last check and each contest's calendar date, weekday, and start time
in the device timezone. Daily and activity reminder offsets, the LeetCode reset,
and platform-day keys remain anchored to UTC. The default System option follows
Android's clock format. A 12 hr or 24 hr override applies to reminders, last-checked
times, contest times, and the widget. Existing overrides survive upgrades.

## Implemented but disabled: ringing alarms

`AlarmFeature.ENABLED = false` remains false. The Alarm Settings block has an off, disabled ringing switch and an availability note. Explicit user approval and device verification are still required before enabling ringing. Normal reminder
notifications, including the final stage, and API retries remain active.

The inactive implementation uses a bundled sound and foreground playback service,
with Stop and 10-minute Snooze controls. Rings last up to 60 seconds; snoozed and
unattended repeats count toward a maximum of three rings, bounded by UTC midnight.
Stop cancels repeats; completion and relevant settings changes cancel the occurrence.
Occurrence state survives process restarts and supports restoration after reboot.
Its final-failure fallback would ring only for an unsolved or unknown cached status,
not a known solved status. No fallback ringing occurs while the feature is disabled.

Playback, notification actions, and layout still require device/emulator verification.
