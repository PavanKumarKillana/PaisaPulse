# Android Compatibility Matrix

This matrix records evidence, not compatibility promises. A parser fixture proves only that the supplied text matched in a unit test. It does not prove that an app exposes that text on a particular Android version or device.

## Detection paths

- UPI/payment app notifications use Android `NotificationListenerService`. The app package is retained as source context, but parsing is based on exposed transaction wording rather than a fixed package allowlist.
- Bank SMS uses Android `SMS_RECEIVED` with `RECEIVE_SMS`, independently of the SMS application that displays the message. Only new incoming broadcasts are processed; the app does not read SMS history.
- WhatsApp, Telegram, and other internet messaging services are not SMS providers and are not supported as transaction sources. Any future support would be a separate, optional notification source and would be limited to visible notification text.
- Credits and debits are parsed separately. Missing amounts, generic text, and redacted content are not turned into transactions. Matching UTRs and a time/amount window reduce duplicates; they cannot guarantee deduplication when sources expose different or no references.

## Evidence matrix

| Payment app / bank source | Android method | Wording and fields covered by unit tests | Unit-tested | Emulator-tested | Real-device-tested | Known limitations |
|---|---|---|---|---|---|---|
| PhonePe | Notification listener | Paid-to debit; sent-you / received credit; sample amount and UTR formats | Yes, selected fixtures | No | No | Current app notification variants and hidden-content behavior are unverified |
| Google Pay | Notification listener | One paid-to debit fixture | Yes, selected fixture | No | No | Credit wording and current app notification variants are unverified |
| Paytm | Notification listener | One paid-to debit fixture with comma/decimal amount | Yes, selected fixture | No | No | Current app notification variants are unverified |
| BHIM | Notification listener | No distinct provider fixture identified | No | No | No | Readable transaction text may parse through generic rules, but provider coverage is unverified |
| Other UPI/payment apps | Notification listener | A generic unknown-package paid-to notification and amount-only / cashback rejection | Yes, generic parser cases | No | No | Provider-specific wording and availability are unverified; hidden details cannot be inferred |
| HDFC | SMS_RECEIVED | Selected outgoing debit and incoming credit wording; sample amount/reference | Yes | No | No | Other bank templates are unverified |
| SBI | SMS_RECEIVED | One `trf to` outgoing debit fixture | Yes, selected fixture | No | No | Credit and additional debit templates are unverified |
| ICICI | SMS_RECEIVED | One outgoing debit with merchant text containing “credited” and a UPI reference | Yes, selected fixture | No | No | Other bank templates are unverified |
| Axis | SMS_RECEIVED | One incoming credit wording fixture | Yes, selected fixture | No | No | Debit and additional credit templates are unverified |
| Google Messages / Samsung Messages / Vivo Messages / Xiaomi Messages | SMS_RECEIVED | No display-app-specific parser is used; core SMS text fixtures are covered | SMS path unit coverage only | No | No | Message-app independence follows the Android broadcast design but still needs device testing |
| Motorola / Pixel / OnePlus / Oppo / Realme / other OEMs | Standard Android services | No OEM-specific code or per-device tests | No per-OEM evidence | No | No | Notification access and background restrictions vary by OS build/settings |

## Verification ledger

- **Unit-tested:** On 2026-12-20 UTC, `:core-domain:test` passed **47 tests, 0 failures** and `:app:testDebugUnitTest` passed **29 tests, 0 failures**. These are wording, parser, app-flow, and migration tests; they do not establish real provider/device compatibility.
- **Emulator-tested:** None recorded.
- **Real-device-tested:** None recorded.
- **Not yet verified:** All app/provider + Android version + OEM combinations not explicitly represented above.

Before marking a row emulator- or real-device-tested, record the device/emulator model, Android version, payment/SMS source, whether details were exposed, parsed direction, amount/reference result, duplicate outcome, and test date. Do not infer device support from a parser unit test.
