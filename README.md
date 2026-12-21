[# PaisaPulse

**Habit-Aware UPI Expense Tracker & Regional Voice Roast App (Android)**

PaisaPulse automatically detects everyday UPI and bank debit alerts locally on your phone, tracks recurring spending habits, updates a live home-screen budget widget, and delivers witty Telugu/Tenglish voice & text reactions to keep your daily spending in check—without screenshots, bank logins, or ads.

---

## Main Features

- **Automatic UPI & Bank SMS Detection:** Uses Android's `NotificationListenerService` to detect payment alerts from PhonePe, Google Pay, Paytm, BHIM, and bank SMS in Google/Samsung Messages, with `±2 min` & UTR deduplication so dual alerts never double-count.
- **Contextual Roast Engine & Voice Personalities:** Choose between **Dramatic Telugu**, **Sarcastic Buddy**, and **Strict Coach** personalities, plus **Frustrated** (default) or **Normal** voice modes powered by 18 bundled real-voice Telugu/Tenglish clips (with silent/DND & quiet-hours banner fallbacks).
- **Home-Screen Mood Widget (Jetpack Glance):** `4x2` and `4x1` responsive widget showing remaining daily budget, mood state (`CHILL`, `WATCH OUT`, `DANGER`, `BUSTED`), live roast line, 1-tap preset chips, and `+` Quick Add.
- **Spending Insights & 7-Day Trend:** 30-day budget progress, 7-day daily bar chart, top 3 categories, recurring 14-day habit detection, and actionable cut-down tips.
- **Offline-First + Optional Cloud Backup:** Works 100% offline with Room SQLite; syncs idempotently to Supabase (Anonymous Auth + optional Google account linking) with in-app + Edge Function account deletion.
- **System / Light / Dark Theme:** User-selectable appearance in Settings.

---

## Screenshots

> *Screenshots will be added here after capturing final release frames.*

| Home & Voice Insight | 7-Day Insights | Home-Screen Widget | Settings |
| :---: | :---: | :---: | :---: |
| *Placeholder* | *Placeholder* | *Placeholder* | *Placeholder* |

---

## Technology Stack

- **Android:** Kotlin, Jetpack Compose (Material 3), Jetpack Glance, Room (SQLite, `exportSchema = true`), DataStore Preferences, WorkManager, Android Credential Manager.
- **Domain Module:** Pure Kotlin `:core-domain` (unit-tested parser, deduplication, 14-day habit detector, and roast engine).
- **Cloud Backend (Optional):** Supabase (PostgreSQL, Anonymous Auth, Google OAuth Linking, Row Level Security, `SECURITY DEFINER` timestamp-guarded RPC, Deno Edge Function for account deletion).

---

## Installation Instructions (APK)

1. Download the signed release APK (`app-release.apk`) from the **GitHub Releases** page.
2. Open the APK on your Android phone (Android 8.0+ / API 26+) and allow installation from your browser/files app.
3. **Android 13+ Sideload Note (Notification Access):**
   - When enabling **UPI Notification Access** during onboarding, if the toggle is greyed out as a *"Restricted setting"*:
   - Open Android **Settings → Apps → PaisaPulse → ⋮ (top-right menu) → Allow restricted settings**, then return and enable Notification Access.
4. *(Optional)* Add the **PaisaPulse** widget from your launcher's Widgets menu, and add the **Quick Add Spend** tile to your Quick Settings shade.

---

## Permissions & Privacy

- **Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`):** Reads payment notifications **locally** from supported UPI/messaging apps.
- **Notifications (`POST_NOTIFICATIONS`, Android 13+):** Displays heads-up spend alerts and fallback banners when voice is muted or during quiet hours.
- **Internet (`INTERNET`):** Used only for optional Supabase cloud backup and Google account linking.
- **Zero Restricted Permissions:** PaisaPulse does **not** use `READ_SMS`, `AccessibilityService`, `MediaProjection`, screenshots, ads, or analytics SDKs.
- **Data Minimization:** Raw notification text, phone numbers, account numbers, and UTRs are **never** uploaded to the cloud. VPA phone numbers are masked locally (`******1234@upi`).

---

## Known Limitations & Feedback

- **App Lock / Hidden Notifications:** If Android hides notification content (*"Notification from PhonePe"*), PaisaPulse cannot read the amount automatically and instead shows a 1-tap prompt to log it manually.
- **Voice Language:** V1 bundled voice clips are in Telugu/Tenglish.
- **Feedback & Issues:** Open an issue on [GitHub Issues](https://github.com/PavanKumarKillana/payment-track/issues).
](https://github.com/PavanKumarKillana/PaisaPulse?utm_source=chatgpt.com)
