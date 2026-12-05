# Battery and reminder permissions

Current behavior in version **0.4.8** (Android version code **16**): native
notification and exact-alarm setup, Android's direct battery-exemption request,
and one battery reminder on later foreground visits. The battery flow was
introduced in 0.4.6; 0.4.7 removes the old onboarding dialog and adds the direct
Today-to-Permissions navigation.

## Current battery flow

After notification and exact-alarm onboarding, StreakGuard may display an in-app
battery reliability prompt. **Continue** opens Android's battery optimisation
settings, where the user can select StreakGuard and grant an exemption. The app
also provides the route under **Settings → Permissions**.

When the exemption is still missing, the prompt may recur on a later visit.
**Don't show again** suppresses the automatic prompt and keeps the manual Settings
route available. The app reads the actual grant from Android on return. Android
and manufacturer battery restrictions can still affect reminder delivery.

The v0.5.0 optimized app build and device prompt behavior require separate
verification. Earlier builds used a direct approval dialog.
