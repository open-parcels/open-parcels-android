# open-parcels for Android

A native Android app for a self-hosted [open-parcels](https://github.com/open-parcels/open-parcels)
server: your parcels, orders, returns, live map and calendar, readable offline. Kotlin and Jetpack
Compose (Material 3, Material You colours on Android 12+). No Google Play services, no analytics.

<details>
<summary><b>Screenshots</b> (tablet and phone, made-up demo data)</summary>

| Tablet | Phone |
| :---: | :---: |
| <img src="docs/screenshots/tablet-parcels.png" width="480" alt="Parcel list and details side by side on a tablet"> | <img src="docs/screenshots/phone-parcels.png" width="240" alt="Parcel list on a phone"> |
| Parcels: list and details side by side | Parcels: search, filters and the list |
| <img src="docs/screenshots/tablet-parcel.png" width="480" alt="A parcel with map and timeline next to each other"> | <img src="docs/screenshots/phone-parcel.png" width="240" alt="A parcel's details on a phone"> |
| A parcel: map and timeline next to each other | A parcel: progress, delivery date, map, timeline |
| <img src="docs/screenshots/tablet-map.png" width="480" alt="Live map on a tablet"> | <img src="docs/screenshots/phone-map.png" width="240" alt="Live map on a phone"> |
| Live map with map layers and parcels in transit | Live map: couriers and parcels in transit |
| <img src="docs/screenshots/tablet-calendar.png" width="480" alt="Calendar month view on a tablet"> | <img src="docs/screenshots/phone-calendar.png" width="240" alt="Calendar on a phone"> |
| Calendar: month, week and list | Calendar: the month and the day's deliveries |
| <img src="docs/screenshots/tablet-orders.png" width="480" alt="Orders on a tablet"> | <img src="docs/screenshots/phone-orders.png" width="240" alt="Orders on a phone"> |
| Orders with their items and parcels | Orders: open, delivered, archive |
| <img src="docs/screenshots/tablet-settings.png" width="480" alt="Settings on a tablet"> | <img src="docs/screenshots/phone-settings.png" width="240" alt="Settings on a phone"> |
| Settings: server, sync, push, language | Settings |

</details>

## Features

- **Everything the web shows:** parcels, orders, returns, live map, calendar, integrations and
  admin pages. [docs/parity.md](docs/parity.md) lists what is not in the app yet, and why.
- **Live like the website:** while the app is on screen it keeps the server's event stream open,
  so couriers move on the map about every 30 seconds and every change shows at once.
- **Offline first:** everything shown is kept on the device (Room, plus a picture and map-tile
  cache). The app opens without a connection, shows "Offline – reconnecting…" and syncs when the
  network comes back, hourly, and on pull to refresh. Syncs use the server's delta sync
  (`/api/v1/sync`): only what changed since the last one is downloaded, deletions included; the
  first sync, and one after more than 90 days away, loads everything.
- **Edits work offline:** renaming, archiving, changing a status, adding and deleting parcels and
  orders apply at once and wait as "Waiting to send" until the server has them. Admin and
  integration pages need the server and say so.
- **Push without Google:** optional [UnifiedPush](https://unifiedpush.org) through a distributor
  such as ntfy. A push is only a "sync now" ping; it carries no parcel data.
- **Tablets:** a navigation rail, list and details side by side; in landscape a parcel's page has
  two columns, the timeline on its own on the right. Every map has a fullscreen button.
- **English and German**, following the system or chosen in Settings.

## Signing in

Enter the server address, then one of:

- the **admin or reader password**: the app gets its own login (`POST /api/v1/logins`), shown in
  the web UI under logins. The password itself is never stored;
- an **API token** (`opk_…`) made in the web UI, pasted into the password field. Revoke it there
  and the app signs out;
- **Continue without signing in**, when the server lets anyone read.

Tokens are encrypted with a key that never leaves the Android Keystore.

## Install

Needs Android 11 or newer. There are no published releases yet: build the APK yourself (see
Build). Once releases are on the
[releases page](https://github.com/open-parcels/open-parcels-android/releases), add this
repository to [Obtainium](https://github.com/ImranR98/Obtainium) for updates. Signing
certificate SHA-256 of the official builds:

```
9A:F9:CB:E7:EA:8F:B6:39:19:E7:6F:1C:CC:4E:DF:96:1B:41:82:9F:21:CF:71:A5:B1:AF:89:DC:F2:48:A3:D3
```

## Push details

The app registers as a UnifiedPush receiver (`org.unifiedpush.android:connector`). The endpoint
goes to `PUT /api/v1/push/endpoints/{id}` with `{"endpoint": "<https URL>", "name": "Android ·
<model>"}`; `{id}` is a random id the app makes once and keeps. It is sent again when the
distributor changes the endpoint and after each sign-in, and removed with `DELETE` on sign-out or
when push is switched off. A server without push support answers 404: the setting then says so
and the app keeps its hourly and on-reconnect syncs.

## Build

Needs a JDK 17+ and the Android SDK (platform 36).

```sh
scripts/build.sh                 # debug APK, lint (warnings are errors), unit tests
scripts/build-release.sh         # signed release APK in dist/
```

The release key is never in the repository. `scripts/build-release.sh` takes `release.jks` and
`keystore.properties` from `$OPENPARCELS_KEYS` (default `~/.config/open-parcels-android`); Gradle
itself reads the properties file named by `OPENPARCELS_SIGNING_PROPERTIES` (or
`-Popenparcels.signing=…`). `scripts/web-strings.py` copies the web UI's wording into the app, so both
say the same thing.

Design decisions, such as keeping important controls out of the bottom-right corner, are in
[docs/decisions.md](docs/decisions.md).

## License

[Unlicense](LICENSE): public domain.
