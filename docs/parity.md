# Feature parity with the web UI

Corrected 2026-12-10 after the audit: logos, theme previews and item pictures only showed once
server-relative paths were resolved; lists beyond the first page, timelines after a sync and
the Tailscale login link were fixed then too.

Screen by screen through `open-parcels/web/src` (routes in `router.tsx`), checked 2026-12-10.
✅ = in the app, ❌ = not (with the reason). Every page reads from the Room copy first and works
offline; writes are either queued (parcels and orders) or need the server and say so (admin,
integrations). Readers and anonymous access see write controls disabled with a one-line reason.

## Shell (`layout/`)

| Feature | App |
| --- | --- |
| Navigation: Parcels, Live map, Orders, Returns, Calendar | ✅ bottom bar + "More" on phones, rail on tablets |
| Integrations, Admin groups | ✅ (Admin and edit controls only work for the admin role) |
| Log in (admin / reader), reading without login | ✅ sign-in screen, "Continue without signing in" |
| Log out | ✅ Settings |
| Live event stream (SSE) for instant updates | ✅ open while the app is on screen (courier positions about every 30 s, every other event at once, resumed with Last-Event-ID); in the background UnifiedPush pings, hourly, on reconnect |
| Reader-password notice banner (dismiss) | ❌ admin-only web hint; the reader password itself is in Admin → Settings → Security |
| API docs link | ❌ developer page, not useful on a phone |

## Parcels (`parcels/ParcelsPage`, `ParcelCard`, `ParcelTable`)

| Feature | App |
| --- | --- |
| Active / Delivered / All, include archived | ✅ Active, Delivered, Archive, All |
| Search | ✅ |
| Filter by carrier | ✅ |
| Sort (updated, name, status, expected, carrier) | ✅ |
| Card: picture or carrier logo/monogram, name, carrier words or carrier · number, ETA / stops away, status badge | ✅ |
| Table view | ❌ cards fit phones and tablets; same information |
| Track a parcel (number, label; no carrier picker, the server asks every provider that takes the number, decision record 0008) | ✅ queued offline |
| Lookup badge "not found" | ✅ in details ("Carrier lookup") |

## Parcel detail (`parcels/ParcelDetailPage`)

| Feature | App |
| --- | --- |
| Header: picture, carrier name, title, status, "set by hand", archived | ✅ |
| Rename, archive/unarchive, mark (not) delivered, change status, delete | ✅ queued offline |
| Check now | ✅ needs the server |
| Delivery card (expected window / stops away / delivered at) with delivery photo | ✅ |
| Usual arrival (prediction) | ✅ |
| Timeline with the web's texts, kinds, locations, and each scan's source (`provider`, "Reported by …") | ✅ plus status colours/icons and day groups |
| Items, "also in this order" | ✅ |
| Sources (0008): tick to ask or stop asking a tracking source (`PATCH …/sources/{connection_id}`), "Ask now" (`POST …/sources/{connection_id}/ask`), its answer, when it asks next (`next_ask_at`), "leads", kind, read by, last seen | ✅ ticking and asking need the server and the admin role |
| Facts (tracking number + copy, carrier says, lookup, pickup point, sender, direction, orders, updated, carrier page) | ✅ |
| Map: parcel place, live courier, courier track, home | ✅ server tiles, disk-cached |

## Orders (`orders/`)

| Feature | App |
| --- | --- |
| Open / Delivered / Archived / All with the web's empty texts | ✅ |
| Search, sort (placed, name, status, total, return by) | ✅ |
| Card: picture or shop logo, name, shop, date, total, status | ✅ |
| Detail: status, shop · number, placed, return by, total ("at least"), digital | ✅ |
| Archive facts (archived / kept / automatic, why) | ✅ |
| Rename, archive, unarchive, archive automatically, delete | ✅ queued offline |
| Parcels of the order, items with "in parcel …" | ✅ |
| Returns of the order | ✅ |
| Open at the shop | ✅ |

## Returns (`returns/`)

| Feature | App |
| --- | --- |
| Open / Closed / All, count | ✅ |
| Return card: items, order link, status, return by, drop-off, cost, refund, reason, tracking (to parcel), label | ✅ |

## Calendar (`calendar/`)

| Feature | App |
| --- | --- |
| Month, week, list | ✅ (month shows the chosen day's entries below) |
| Day and year views | ❌ the month grid with its day list covers a day; a year grid does not fit a phone |
| Expected, delivered, return-by entries; tap opens parcel/order | ✅ |
| ICS feed (create, subscribe) | ✅ admin only (as on the server); opens a webcal:// link in a calendar app that handles it |

## Live map (`map/`)

| Feature | App |
| --- | --- |
| Active parcels at their place, live couriers, home | ✅ |
| Summary line, "in transit" list | ✅ |
| Base layer choice, pinch and button zoom | ✅ |
| Overlay layers | ✅ chips on the Live map; the picked style and overlay are kept per device and used by every map |
| Animated route, vehicle icons | ✅ vehicle icons from the server's `transport`; the track is dashed and dotted, not animated (❌ animation: battery) |

## Integrations (`connections/`, `consumers/`, `providers/`)

| Feature | App |
| --- | --- |
| Sources: list with state, reason, carrier message, last/next run | ✅ |
| Add connection: provider picker (search), inbox, kind, name, config and sign-in forms from the schema | ✅ |
| Edit, enable/disable, sync now, clear data (with counts), remove | ✅ |
| Sign-in: credentials/API key, interactive steps (form, code, email link, choice, approval) | ✅ |
| Sign-in through the browser extension | ✅ replaced by an in-app WebView that catches the final address when the carrier redirects to it in the page; otherwise the address is pasted by hand |
| Actions (tasks, links, destructive confirm), jobs (cancel, resume, start over) | ✅ |
| Stats header (connections, working, on the way …) | ❌ the list shows every state already |
| Inbox readers (which providers read the inbox) | ❌ not shown yet |
| Notifications: list, enable, test, add/edit with settings, secret, rules (events, directions, connections, digest, language, quiet hours), remove | ✅ |
| Carrier plugins: installed (auto-update, update, roll back, uninstall), available verified/community, consent screen, install from URL, from file | ✅ |
| Themes: list with previews, carrier theme switches | ✅ a chosen theme colours the whole app from its tokens (background, panels, text, accent, status, map), with its corner radius |
| Full web theme styling (fonts, CSS) | ✅ tokens and bundled fonts; ❌ a theme's own stylesheet (`css`), which only a browser can apply |

## Admin (`admin/`, `settings/`)

| Feature | App |
| --- | --- |
| Home location: address search, postcode, country, remove | ✅ |
| Default parcel label | ✅ |
| Admin password change / reset; reader password set / reset | ✅ |
| Server settings: every key, source, apply mode; edit, reset | ✅ |
| Data: counts, sizes, clear (archived events, raw answers, caches, older than, everything) | ✅ |
| Backups: schedule, last, files, back up now | ✅ |
| Tailscale: status, switches, publish, exit node, routes, sign in (key/link), sign out, reset | ✅ (advanced serve port/protocol/path and extra args: ❌ rarely changed from a phone) |
| Status: overall, checks, connections, inboxes, scheduler, stream, backups, consumers, official set | ✅ |
| Diagnostics | ✅ shown and copyable (no file download) |
| Loading and error states on admin and integration pages | ✅ with "try again"; the last copy stays visible |
| API tokens: create (shown once), revoke; logins: list, log out | ✅ |
| Language | ✅ the app's own setting (system, English, German) |
