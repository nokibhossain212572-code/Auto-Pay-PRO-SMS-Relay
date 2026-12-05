# Auto Pay PRO SMS Relay

Android companion app that forwards incoming bKash and Nagad payment SMS messages to the Auto Pay PRO API for automatic payment verification.

## Setup

1. Build and install the debug APK from the **Actions** tab, or build locally with Android Gradle.
2. Open **Auto Pay PRO Relay** on the phone that receives merchant payment SMS messages.
3. Set the webhook URL to:

   `https://auto-pay-pro-api.nokibhossain212572.workers.dev/api/add-balance/sms-webhook`

4. Enter the relay secret provided by the Auto Pay PRO administrator in the app. It is stored locally in app preferences; do not commit it to this repository.
5. Save settings and grant SMS permission.
6. Keep the phone connected to the internet so queued messages can be delivered.

## Build locally

Requires JDK 17 and Gradle 8.9:

```bash
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## Security

- Never put the relay secret in source code, GitHub commits, screenshots, or public issue reports.
- This app is intended to forward payment notification SMS only.
- It does not need or request a bKash/Nagad PIN, OTP, or account password.
