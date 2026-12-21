# PaisaPulse for Android

Track everyday spending from payment alerts, review where and when money goes, and get practical insights in one place. PaisaPulse keeps its transaction database on your phone and can optionally sync transaction records to the configured cloud account.

## Features

- **Automatic payment detection:** Reads new notifications that Android makes available to its notification listener and incoming bank transaction SMS broadcasts. Parsing uses recognizable payment wording and does not require a fixed UPI-app allowlist. Detection cannot recover details hidden by Android or the payment app.
- **Credits and debits:** Separates money received from money spent. Unknown or ambiguous messages are not counted as spending.
- **Duplicate reduction:** Notification and SMS entries are matched using a UTR when available or transaction details and a time window. Matching reduces duplicates but cannot guarantee deduplication when sources provide different information.
- **Spending analytics:** Daily 7-day and 30-day charts, historical date navigation, category breakdowns, hourly timing charts, weekly patterns, and category/merchant reduction estimates based on recorded spending. Estimated savings are separate from actual spending.
- **Ask PaisaPulse:** Suggested and manual questions receive deterministic answers based on recorded transactions. Answers work offline; no paid generative AI service is used.
- **Home tools:** Daily spend overview, home-screen widget, quick-add tile, spend alerts, and settings for detection, appearance, and updates.
- **Optional cloud backup:** If cloud sync is configured and enabled, transaction records can be synced through Supabase. Core transaction tracking and Ask PaisaPulse calculations work locally.

## Screenshots

### Home Dashboard

<p align="center">
  <img src="docs/screenshots/home.jpeg" width="220" alt="PaisaPulse Home Dashboard">
</p>

<p align="center"><em>Daily spending summary, recent activity, and quick actions.</em></p>

### Daily Spending

<p align="center">
  <img src="docs/screenshots/daily-spending.jpeg" width="220" alt="PaisaPulse Daily Spending">
</p>

<p align="center"><em>Period totals, day-by-day chart, category breakdown, and selected-day transactions.</em></p>

### Spending Timings

<p align="center">
  <img src="docs/screenshots/spending-timings.jpeg" width="220" alt="PaisaPulse Spending Timings">
</p>

<p align="center"><em>Hourly chart and morning, afternoon, evening, and night summaries.</em></p>

### Where Can I Save?

<p align="center">
  <img src="docs/screenshots/where-can-i-save.jpeg" width="220" alt="PaisaPulse Where Can I Save">
</p>

<p align="center"><em>Actual category and merchant spending alongside adjustable savings estimates.</em></p>

### Ask PaisaPulse

<p align="center">
  <img src="docs/screenshots/ask-paisapulse.jpeg" width="220" alt="PaisaPulse Ask PaisaPulse">
</p>

<p align="center"><em>Suggested spending questions with answers grouped under each question.</em></p>

### Settings

<p align="center">
  <img src="docs/screenshots/settings.jpeg" width="220" alt="PaisaPulse Settings">
</p>

<p align="center"><em>Detection status, alerts, appearance, account options, and app updates.</em></p>

## Install or update

1. Download [`app-release.apk`](https://github.com/PavanKumarKillana/PaisaPulse/releases/latest) from the latest release.
2. Open the APK from the browser or file manager and follow Android's install prompts. Android may ask you to allow installs from that source.
3. To update an existing PaisaPulse installation, install the release APK over the existing app. The package ID and release signing certificate are retained across releases.
4. In PaisaPulse, open **Settings → App Updates → Check for Updates** to check GitHub Releases. Before installing an update, the app checks the published size and SHA-256 metadata. You can also download from the [release page](https://github.com/PavanKumarKillana/PaisaPulse/releases).
5. Enable Notification access and, if desired, SMS detection using the controls in onboarding or Settings. Android may use different Settings labels by version and device.

## Play Protect notice

Some users may see a Google Play Protect warning when installing the GitHub-distributed APK. Google's exact detection reason for PaisaPulse is unknown; this notice does not claim that a warning is definitely a false positive or that it is definitely caused by permissions.

Comparing the v1.0.4 and v1.0.5 APKs found no new permissions and no functional DEX changes: the manifest and DEX differences were version metadata/strings, with a generated baseline profile also differing. That comparison does not reveal Google's detection reason.

Review the release page and published APK checksum, and follow the Play Protect information shown by Android. Do not disable Play Protect to install PaisaPulse.

## Permissions and special access

| Access | Why PaisaPulse uses it |
|---|---|
| **Notification access** (`BIND_NOTIFICATION_LISTENER_SERVICE`) | Android lets the listener receive newly posted notifications. PaisaPulse reads available title/text fields to look for recognizable payment transactions. Hidden notification content is not inferred. |
| **Receive SMS** (`RECEIVE_SMS`) | Receives new incoming SMS broadcasts so bank transaction messages can be parsed. The app does not declare `READ_SMS` and does not scan SMS history. |
| **Post notifications** (`POST_NOTIFICATIONS`) | Shows spending alerts and update/detection feedback where allowed by Android. |
| **Internet** (`INTERNET`) | Checks GitHub Releases and downloads release metadata/APKs. It is also used for optional Supabase sync and account-linking features when configured. |
| **Install packages** (`REQUEST_INSTALL_PACKAGES`) | Supports the in-app APK update flow: the app checks whether Android allows it to request an install and then opens the system package installer. Android requires user approval for this source. |
| **WorkManager support** (`WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`) | Added by the AndroidX WorkManager dependency for scheduled work and network constraints. |

The release also contains AndroidX's app-specific dynamic receiver permission. It is not a user-granted permission. PaisaPulse does not request `READ_SMS`, contacts, call logs, location, camera, microphone, or accessibility access in its app manifest.

## Privacy and network behavior

- Notification and SMS text is read for local parsing. The raw notification/SMS body and UTR are not fields in the transaction sync payload.
- Transactions are stored in the local Room database. If Supabase sync is configured and activated, the sync payload includes client transaction ID, amount, category, **label** (which may identify a merchant or user-entered text), time bucket, source, status, spent/updated timestamps, and deleted state. Do not treat the label as anonymous. The payload does not include `merchantRaw` or UTR.
- Google account linking sends authentication information through the configured Supabase auth flow. Cloud/account features require network access; local transaction capture and deterministic Ask PaisaPulse answers do not require cloud sync.
- The update checker contacts the GitHub Releases API and downloads `update.json`; when the user chooses an update, it downloads the APK and validates the declared size and SHA-256 before opening Android's installer.
- No ads or app analytics SDK is declared in the application's direct dependencies. Android, Google Play Protect, GitHub, and the configured Supabase service have their own network and privacy behavior.

## Troubleshooting and FAQ

### UPI payments are missing

Check **Settings → Detection Setup** and enable Notification access. Some apps hide amounts or payment details; PaisaPulse cannot infer hidden data. Use the detection test after a new payment and check whether the source app showed readable details.

### Bank SMS transactions are missing

Check the SMS detection status and grant SMS permission if you want this source enabled. Only new incoming SMS broadcasts are processed; existing SMS history is not scanned. Unsupported bank message wording will not be guessed.

### A transaction appears twice

Notification/SMS matching uses UTR when available and a time/amount fallback. If the two sources expose different amounts, references, or times, a duplicate can remain. Review the transaction history and remove or edit the duplicate in the app.

### Why is an amount not in spending totals?

Credits are kept separate from spending. Unknown, invalid, deleted, zero, and negative entries are excluded from spending analytics.

### Does Ask PaisaPulse send questions to an AI service?

No. Its current question answering is deterministic and uses local transaction data.

### Where do I report an issue?

Use [PaisaPulse Issues](https://github.com/PavanKumarKillana/PaisaPulse/issues). Redact personal message text, names, phone/account numbers, UTRs, and other private data before posting.

## Release history

- [PaisaPulse v1.0.5](https://github.com/PavanKumarKillana/PaisaPulse/releases/tag/v1.0.5) — corrective update version `1.0.5` / code `5`; includes the v1.0.4 UI with a higher version code so installed v1.0.4 users can detect it.
- [All PaisaPulse releases](https://github.com/PavanKumarKillana/PaisaPulse/releases)
