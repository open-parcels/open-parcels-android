# open-parcels for Android

A native Android client for a self-hosted open-parcels server:
parcels and orders, readable offline. Kotlin, Jetpack Compose (Material 3, Material You colours on
Android 12+), Room, WorkManager, OkHttp, Coil. No Google Play services, no analytics.

- Sign in with the server address and password (`POST /api/v1/logins`), optionally as `reader`.
  Tokens are sealed with an Android Keystore key; refreshes go through one mutex because each
  refresh token works once.
- Parcels (active / delivered / archive), orders (open / delivered / archive), search, pull to
  refresh, details with journey and items; list and detail side by side on tablets.
- Everything shown lives in Room and pictures in a disk cache: the app opens offline, shows a
  "Reconnecting…" banner and syncs when the network returns, plus hourly.
- Read only for now: no edits, so nothing needs queuing offline.

## Build

Needs the Android SDK (platform 36) and a JDK 17+. On the NAS:

```sh
~/scripts/nas-heavy -l open-parcels-android -w 7000 -- ~/scripts/bb bash -c 'cd /mnt/tertiary_cache/t3/repos/open-parcels-android && scripts/build.sh'
```

`scripts/build.sh` builds the debug APK, runs lint (warnings are errors) and the unit tests.

## Open

UnifiedPush notifications, edit actions (rename, archive, mark delivered) with an offline queue,
release signing, F-Droid / IzzyOnDroid / Accrescent.
