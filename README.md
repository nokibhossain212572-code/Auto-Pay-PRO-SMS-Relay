# Auto Pay PRO SMS Relay

Android companion app for forwarding incoming bKash and Nagad payment SMS to the Auto Pay PRO SMS Bridge.

## Setup

1. Build/install the latest APK from this repository's **Actions → Build Android APK** artifact.
2. Open **Auto Pay PRO SMS Relay** on the phone that receives the bKash/Nagad payment SMS.
3. In the Auto Pay PRO Admin Panel, open **SMS Manager → Generate Pairing Code**.
4. Enter that one-time code in the Android app and tap **PAIR THIS PHONE**.
5. Grant SMS permission. Keep mobile data/Wi-Fi enabled.
6. The app queues each unique transaction in Android WorkManager and sends it to:
   `/api/sms-bridge/verify`
   using the paired device token. No webhook secret is manually entered in the APK.

## Payment verification

The API checks the official incoming-money SMS structure, provider, payer number, transaction ID, amount, and the user's active Add Balance request. An exact match within the five-minute request window is credited atomically. Duplicate transaction IDs are blocked. Late, mismatched, or unmatched messages are stored for Admin review and are not auto-credited.

SMS notification matching is not the same as a direct provider settlement API. For financial-grade confirmation, independently reconcile against the bKash/Nagad account statement.

## Build locally

Requires JDK 17 and Gradle 8.9:

```bash
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Security

- Pairing codes are single-use and expire automatically.
- The long-lived device token is stored in the Android app's private preferences and can be revoked from Admin SMS Manager.
- Never share OTPs, PINs, or account passwords.
- Use only on the phone that receives the payment notification SMS.
