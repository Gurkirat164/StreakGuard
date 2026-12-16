# Versioning

App versions use `major.minor.patch` in `app/build.gradle.kts`.

- Small changes and fixes increment the last number (patch), for example `0.4.2` → `0.4.3`.
- Larger changes increment the middle number (minor) and reset the patch number, for example `0.4.3` → `0.5.0`.
- Before any future version bump, tell the user the exact proposed version and ask: "I'm version bumping to X.Y.Z. Should I?" Wait for confirmation before editing the version, unless the user has already explicitly approved that exact version.
- Increment Android's `versionCode` whenever an approved `versionName` bump is applied.

The user requested a patch bump with the timezone rollback: `0.4.2` → `0.4.3`, with `versionCode` changing from `10` to `11`.

The user explicitly approved `0.4.4` with `versionCode` `12` for the Settings V2 and custom notification-time popup implementation.

The user approved the next patch version, `0.4.5` with `versionCode` `13`, for the
Settings v3 battery optimisation card and reminder-reliability prompts.

The user explicitly approved `0.4.6` with `versionCode` `14` for the native
battery-exemption request, single launch reminder, missing-permission warning,
and conditional Settings permission section on branch `optimizartions`.

The user explicitly approved `0.4.7` with `versionCode` `15` for the Today username
warning and direct username dialog, together with the startup permission,
repository cleanup, LeetCode app-opening, and permission navigation changes.

The user explicitly approved `0.4.8` with `versionCode` `16` for the separate
post-save submission-access check and Today privacy-settings warning/link.

The user explicitly approved `0.5.1` with `versionCode` `18` for the Upcoming
Contests schedule, the home-screen contests widget, and the v0.5.1 audit fixes on
branch `v0.5.1-QOL-Changes`.
