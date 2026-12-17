# Data & storage

Diagnostic events use private `noBackupFilesDir/diagnostics` with a seven-day/10 MB
rolling limit. Temporary shared ZIPs use a narrow cache directory exposed through
FileProvider. See [Debug diagnostics](diagnostics.md).

Checks and preferences are stored in Android's private app storage. There is no
StreakGuard server or account. LeetCode requests include the public username.
Android backup is enabled in the manifest; backup/restore behavior depends on the
system and device settings. See [the privacy policy](../Policies/privacy-policy.html).

## Room database: `streakguard.db`

Database version **4**, table `check_log`. A unique platform/date index keeps one row
per platform day. Consecutive daily solves are queried from the relevant date.

| Column | Type | Meaning |
|--------|------|---------|
| `id` | INTEGER | Auto-generated primary key |
| `platformId` | TEXT | Platform identifier, currently `leetcode` |
| `date` | TEXT | UTC platform day, `yyyy-MM-dd` |
| `completed` | INTEGER | Completion value; meaningful when `known` is true |
| `known` | INTEGER | Whether completion status is known |
| `checkedAtEpoch` | INTEGER | Check timestamp in milliseconds |
| `challengeTitle` | TEXT, nullable | Daily challenge title |
| `challengeUrl` | TEXT, nullable | Challenge browser URL |
| `streak` | INTEGER, nullable | Platform-reported streak |
| `difficulty` | TEXT, nullable | Easy, Medium, or Hard |
| `questionNumber` | TEXT, nullable | LeetCode frontend question ID |

Migration 1 to 2 added URL, streak, and known status; migration 2 to 3 added
difficulty and question number. Migration 3 to 4 keeps the latest existing row per
platform/day and adds the unique index. All three migrations are registered.

Failed checks preserve existing same-day data where available instead of replacing
known status with unknown. Cache rows are only reused when `checked_username`
matches the active username. Today can reuse the most recent streak across days.

## DataStore Preferences: `settings`

| Key | Default | Purpose |
|-----|---------|---------|
| `username_<platformId>` | Empty | Public username |
| `platform_choice_leetcode` | `true` | User’s Platforms switch, independent of profile validity. Upgrades read the old preference for eligible accounts. |
| `verified_username_<platformId>` | Empty | Username confirmed by profile test |
| `checked_username_<platformId>` | Empty | Username associated with cached checks |
| `reminders_enabled` | `true` | Scheduled reminder enable switch |
| `haptics_enabled` | `true` | Vibration for all reminder tiers, test notifications, and connection-failure notices |
| `sync_on_open` | `true` | Refresh on activity start |
| `sync_interval` | `15` | Periodic sync minutes: 15, 30, or 60 |
| `completed_day_<platform>_<username>` | absent | Last confirmed solved UTC day for this account; expired markers do not suppress a new day |
| `display_timezone` | `UTC` | Settings reminder-time display zone; `DEVICE` resolves to device zone |
| `platform_reminder_daily-potd_minutes` | `360,180,60` | Up to eight unique offsets in minutes before the UTC reset, including an empty schedule |
| `use_24_hour_time` | absent | System follows Android. Explicit 24 hr stores `true`, 12 hr stores `false`. Selecting System removes the key. |
| `alarms_enabled` | `false` | Ringing preference; Settings cannot enable it while the hard feature gate is false |
| `battery_prompts_suppressed` | `false` | Permanently suppress automatic battery prompts; manual requests remain available |
| `battery_request_attempted` | `false` | The system battery settings route has been opened; later visits use the single app reminder |
| `permission_setup_complete` | `false` | Native notification and exact-alarm request flow completed |
| `username_status` | `VALID` for legacy installs | LeetCode profile state: `PENDING`, `VALID`, or `INVALID`; pending/invalid accounts have checks disabled |
| `username_revision` | Empty | Random revision changed on each save; rejects stale deferred validation results |
| `leetcode_profile_access` | `UNAVAILABLE` | Separate post-save submission access result: `PUBLIC`, `RESTRICTED` (null history), `NO_SUBMISSIONS` (empty history), or `NOT_FOUND`; reset on account changes |

The former `check_hour` / `check_minute` daily-time setting is no longer used.
There is no current "confirm when done" setting. Legacy `reminder_hours` values are read as minutes without shifting delivery times; saving custom times writes `platform_reminder_daily-potd_minutes`. The older three-tier `reminder_minutes` format remains readable. Malformed settings fall back to the defaults. The ringing toggle is present but disabled pending approval.

## Contest and reset state

- `contest_cache_<platform>` stores public contest schedules and their last fetch time.
- `contest_failed_<platform>` records a failed refresh until the next successful write. Failures leave the saved schedule intact.
- `contest_platform_filter` stores the Contests tab's selected provider keys. An absent key shows all platforms.
- Contest enable switches and lead times are stored independently per provider, with the existing LeetCode preference keys preserved.
- A cache generation rejects network results that started before local data was deleted. A separate pending-reset flag allows interrupted history deletion to finish on restart.
- `platform_reminder_alarms` records scheduled contest alert identities and delivery receipts for deduplication across alarm and worker paths.

## Durable scheduling state

- `username_status` stores `PENDING`, `VALID`, or `INVALID` for LeetCode;
  `username_revision` changes on every save. Deferred results apply only to the
  same pending account revision. Existing installations without these keys keep
  their prior behavior until their next username save. A username save resets
  LeetCode completion markers, checked/verified-account state, and cached history.
- WorkManager's unique `username_validation` work waits for a connected network,
  retries unavailable servers, validates pending profiles, and refreshes account
  data. Pending validation is also recovered on app open and reboot. Deleting
  local data cancels this work and clears its account state.
- The same worker checks submission access after validating the saved username.
  Access results apply only to the matching username/revision/status and never
  change username validity or the platform-enabled preference. Returning to Today
  enqueues another check, including after opening LeetCode privacy settings.
  Failed requests retry without replacing the last result. Clearing app data
  removes the access result along with the account. Empty history can mean hidden
  submissions or a new account; the Today warning explains both possibilities.
- SharedPreferences `reminder_delivery`: delivered keys, finished attempts, and
  continuous-outage notice state. Delivery keys include UTC day, tier, and username.
- SharedPreferences `reminder_retries`: pending retry day, attempt, timestamp, and
  signature per tier. Signatures include username, platform enable state, and offsets.
- SharedPreferences `challenge_alarm`: inactive ringing occurrence token, day,
  platform, username, title, ring count, and next trigger. Ringing is disabled by
  `AlarmFeature.ENABLED = false`.
- WorkManager stores periodic sync and queued reminder work in its own internal storage.

## Deletion

Settings > Others > Delete all your data clears saved preferences and Room history,
notifications, delivery/outage state, pending reminder retries, and ringing state.
The permission-setup-complete flag is retained as true. Countdown work is cancelled and
periodic sync is re-established at its default interval; the empty username prevents
platform checks until configured again. The LeetCode account is unaffected.
Deletion is serialized with checks to prevent an in-flight fetch restoring history.

## Time rules

- Platform day keys, completion cutoffs, countdown, and reminder offsets use UTC.
- Settings formats reminder times in the selected zone (UTC by default).
- Today timestamps follow the device timezone and the app's 12/24-hour preference; its
  reset-time text also uses the device timezone.
- Changing Settings' display timezone does not reschedule or shift reminder instants.
  System clock/timezone broadcasts re-arm the UTC-based schedule.
- Further timezone redesign is deferred as recorded in [TODO.md](../TODO.md).
