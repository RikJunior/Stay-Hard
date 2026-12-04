# STAY HARD

Native Android app (Kotlin, Compose, Material 3, Room, DataStore). Offline, no account.

## Build
Open the folder in Android Studio (Ladybug or newer) and let it sync — it generates the Gradle wrapper jar and downloads dependencies.
Run on a device, or: Build → Build APK(s). CLI (after sync): `./gradlew assembleDebug`
APK: `app/build/outputs/apk/debug/app-debug.apk`

Status: stage 3.1 (database hardened after audit). See docs/DATABASE.md and docs/DATABASE_AUDIT.md. Not compiled in the authoring environment (no Android SDK there). Dependency versions are pinned in `gradle/libs.versions.toml`; if Studio suggests updates, accept them.

## Cloud build
GitHub Actions (`.github/workflows/android.yml`) runs `./gradlew testDebugUnitTest` and `./gradlew assembleDebug` on every push to `main` and on demand, and uploads the APK as the `stay-hard-debug-apk` artifact.
If the repository has no Gradle Wrapper yet, the first run generates it and uploads `gradle-wrapper-files`: commit those four files. After the first successful run also commit `app/schemas/` (artifact `room-schemas`).

## Security
No secrets are stored in this repository. OAuth client secrets (e.g. Strava) must NEVER be placed in the app or its APK — an APK can be decompiled. Use PKCE or a small server-side token exchange when that integration is built.

## Debug signing key
Debug APKs are signed with the public, non-secret `app/debug.keystore` so updates install over each other without losing data. It is for debug builds only and is blocked from the release build. Details and limits: `docs/DEBUG_KEY.md`.
