# Contributing and reporting

Thanks for helping improve Pi Pocket for Android. The project packages upstream open-source work for
Android, so clear reports and focused changes are especially useful.

## Report a bug

Open an issue with:

1. Phone model, Android version and app version.
2. What you expected and what actually happened.
3. The exact steps to reproduce.
4. Whether the problem appears in the in-app WebView, Chrome, the drawer or a notification.

If Debug logging was enabled, attach the shared log file from **Drawer → Debug → Share file**.
Logs automatically redact sign-in tokens, Bearer values, secret JSON fields, private IP addresses
and email addresses before they are written or shared. Do not paste screenshots that contain your
owner sign-in link, provider keys or session content.

For a crash during startup, include the last screen you saw and whether the Linux guest had finished
provisioning. The app writes diagnostics to `/storage/emulated/0/.pi-pocket/` when All files access
is granted.

## Suggest an improvement

Describe the user problem first, then the change you would like. If it concerns the Android shell,
say which part: launch screen, drawer, notifications, permissions, backup/restore, updates or browser
handoff. Changes to the web experience itself belong in the upstream Pi Pocket project.

## Develop

Requirements: JDK 21 and Android SDK with API 37 for compilation, API 36 target, arm64-v8a.

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug
```

Set the SDK path in the gitignored `local.properties`:

```text
sdk.dir=/path/to/android-sdk
android.aapt2FromMavenOverride=/path/to/arm64/aapt2
```

The debug variant is signed with the default debug key, so no keystore is needed for local work. The
release variant requires the maintainer signing keystore, and the build stops with an explanatory
error when it is not configured. Releases are produced by `.github/workflows/release.yml`, which
reads the keystore from repository secrets, so you do not need it to contribute.

If you do hold the keystore, point the build at it through `local.properties`:

```text
pocket.keystore.file=/path/to/keystore.jks
pocket.keystore.password=...
pocket.keystore.alias=pocket
```

Never commit `local.properties`, keystore files, logs, session data or generated APKs.

## Pull requests

- Keep native Android surfaces on Material 3 Expressive with Material Icons; keep brand marks as
  vectors.
- Derive colours from the active page theme, not from the system night mode or Android dynamic
  colour.
- Keep the click effects rounded, not rectangular.
- Keep comments about what the code does, not change history.
- Build debug locally before submitting; `debug.yml` builds every pull request as an additional check.
- Do not change the pinned provider keys, tokens or upstream package names in a UI PR.

By contributing you agree that your contribution is licensed under Apache License 2.0.
