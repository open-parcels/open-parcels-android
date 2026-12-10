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
- Edits to parcels and orders (rename, archive, status, add, delete) are applied at once and
  queued in Room until the server has them; admin and integration pages need the server.

## Push

The app registers as a UnifiedPush receiver (`org.unifiedpush.android:connector`, any
distributor such as ntfy; no Google/FCM). A push is only a "something changed, sync now" ping:
its content is ignored and it carries no personal data.

The endpoint goes to `PUT /api/v1/push/endpoints/{id}` with `{"endpoint": "<https URL>",
"name": "Android · <model>"}`; `{id}` is a random installation id the app makes once (32 bytes,
base64url) and keeps. It is sent again when the distributor changes the endpoint and after
each sign-in, and removed with `DELETE /api/v1/push/endpoints/{id}` on sign-out and when push
is switched off. A server without the route answers 404: the setting then reads "Push (needs
server support)" and the app keeps its hourly and on-reconnect syncs. A full server answers
409 `push_endpoints_full`, shown as such.

## Build

Needs the Android SDK (platform 36) and a JDK 17+. On the NAS:

```sh
~/scripts/nas-heavy -l open-parcels-android -w 7000 -- ~/scripts/bb bash -c 'cd /mnt/tertiary_cache/t3/repos/open-parcels-android && scripts/build.sh'
```

`scripts/build.sh` builds the debug APK, runs lint (warnings are errors) and the unit tests.

Release: `scripts/build-release.sh` (from the t3code container) builds the minified, signed
APK into `dist/open-parcels-<version>-release.apk`. The key is never in the repository: it is
`~/.config/open-parcels-android/release.jks` with `keystore.properties` beside it (both mode
600); Gradle reads the properties file named by `OPENPARCELS_SIGNING_PROPERTIES` (or
`-Popenparcels.signing=…`). Signing certificate SHA-256 (for Obtainium / IzzyOnDroid):
`9A:F9:CB:E7:EA:8F:B6:39:19:E7:6F:1C:CC:4E:DF:96:1B:41:82:9F:21:CF:71:A5:B1:AF:89:DC:F2:48:A3:D3`.

## Open

The server side of push (above), F-Droid / IzzyOnDroid / Accrescent listings. See
docs/parity.md for the web features that are not in the app yet.
