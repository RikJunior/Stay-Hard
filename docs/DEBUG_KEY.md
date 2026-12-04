# Debug signing key (public, non-secret)

`app/debug.keystore` (alias `androiddebugkey`, store/key password `android`) is a **deliberately public** key used ONLY to sign **debug** builds.

## Why it exists
Android refuses to install an APK over an installed one if the signing key differs, and the only way out is uninstalling — which deletes the app's data. GitHub Actions would otherwise generate a new random debug key on every run. With one fixed key, every debug APK (CI or local) installs over the previous one and the database survives.

## Limits — read before touching
- **Not a secret.** Anyone can read it in the repository and sign an APK that Android treats as "this app's debug build". Never use it for anything you distribute, and never trust a debug APK from an unknown source.
- **Debug only.** `app/build.gradle.kts` attaches it to the `debug` build type; the `release` build type has **no** signing config on purpose, and a configuration-time check (`afterEvaluate`) fails the build if the key is ever attached to `release`.
- **No production keys or secrets belong in this repository.** A real release key must be generated separately, kept outside the repo (e.g. as encrypted CI secrets) and backed up by the owner. Switching from the debug key to a release key later is a signature change: the app must be uninstalled once — so export a backup (More → Backup) before that.
- CI verifies on every run that the built debug APK's signer certificate equals this keystore's certificate (SHA-256 `5A:15:B1:99:E9:BB:05:1A:8D:7B:6A:5F:0D:52:86:AA:31:9E:BE:18:30:3A:EC:60:D7:2E:6B:CA:53:FB:E9:77`).

## One-time cost now
The APK installed on the phone so far was signed by a key generated on a CI runner. The first APK signed with the fixed key will not install over it: uninstall the old app once. At that point the app has no screens that write data (only the theme setting), so nothing of value is lost; every later debug APK installs as an update.
