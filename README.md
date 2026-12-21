# Device Monitor Pro

A transparent, consent-based Android device companion with a web administration console and API.

## Privacy and safety model
- Every device must be paired by its owner using a one-time code.
- Location and usage access are opt-in, explained in-app, and can be revoked by the device owner.
- Camera access is never automatic or hidden. A camera session can only begin from a visible, user-confirmed screen and must show an active-session indicator.
- No stealth mode, hidden recording, credential collection, or bypass of Android permission controls.
- Devices can unpair/revoke at any time. Sensitive events are audit logged.

## Planned workspace
- `app/`: Kotlin + Jetpack Compose Android client.
- `backend/`: Node.js API, JWT authentication, pairing, device telemetry, consent and audit records.
- `admin-dashboard/`: React/Vite management console.
- `.github/workflows/`: CI build and test pipelines.

## Android build
Requires JDK 17 and Gradle 8.9:
```bash
gradle assembleDebug
```

## Configuration
Backend secrets are supplied through environment variables; never commit production credentials. See `backend/.env.example`.

## Current status
The Android project is being migrated from the previous SMS Relay app. Features are implemented and tested incrementally; do not treat a successful APK build as proof that a backend deployment is configured.
