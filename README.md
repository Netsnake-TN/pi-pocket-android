<p align="center">
<img src="docs/logo.webp" width="160" alt="Pi Pocket logo">
</p>

# Pi Pocket for Android

Pi Pocket for Android puts a complete [Pi](https://github.com/earendil-works/pi) coding-agent
workspace on a phone. It runs the real [Pi Pocket](https://github.com/TannerMidd/pi-pocket) web app
in an Android WebView, backed by a purpose-built in-process Linux engine inside the app itself:
**no root, no proot, no Termux, no second device and no cloud VM.**

Install one APK and the phone has a working Pi Pocket server with persistent sessions and data.

**Download:** the latest APK is on the [GitHub Releases page](https://github.com/Netsnake-TN/pi-pocket-android/releases/latest) — install it directly, no Play Store.

## Previews

<p align="center">
<img src="docs/screenshots/boot.webp" width="48%" alt="Launch screen provisioning the runtime">
<img src="docs/screenshots/sessions.webp" width="48%" alt="Session list grouped by what needs you">
</p>
<p align="center">
<img src="docs/screenshots/session.webp" width="48%" alt="A question answered in a session">
<img src="docs/screenshots/drawer.webp" width="48%" alt="Runtime drawer with live telemetry">
</p>

Everything shown here is the app running on a OnePlus device running Android 15, with no
second machine involved.

## What Pi Pocket is

Pi Pocket is a durable web layer for Pi, Mario Zechner's and Earendil's minimal coding-agent
harness. Pi runs on your machine, in your project, with your own models and your own API keys.
Pi Pocket adds the parts that make an agent usable away from a desk: history that survives restarts,
approvals you can answer from anywhere, several people in one session, and a UI built for reading
long agent output on a small screen.

Everything below runs inside the app on the phone. It is the same web app, not a reimplementation.

## What Pi Pocket gives you

### Work that survives a restart

Every model request, tool call, queued message and subagent is a durable task in one SQLite file.
Kill the server mid-run and start it again: the run continues. A tool call that was cut off reruns
if it is safe to; otherwise the model is told it was interrupted.

That is what makes the phone practical. Locking the screen, a low-memory kill, or a phone reboot
does not throw away a long agent run.

On top of that foundation:

- **`/schedule`** runs a prompt later or on a repeating beat.
- **`/until`** loops until a command exits successfully.
- **`/watch`** watches a pull request and reports when it changes.
- **Background jobs** can be inspected and resumed.

### Agents, and knowing which session needs you

- **Subagents.** Hand a focused task to a subagent without leaving the conversation.
- **Agent Teams.** Start linked child sessions that report back to a lead. They start collapsed in
  the sidebar and expand inline with connectors, so a fan-out of ten workers stays one line.
- **Priority.** Sessions are grouped by what they ask of you rather than when they last ran:

  | Group | Holds |
  |---|---|
  | **Needs you** | A call waiting for approval (longest wait first), failed runs you have not seen, failed subagents nobody dealt with |
  | **Ready to read** | Sessions that finished since you last looked, or that you marked unread |
  | **Working** | Pi or its subagents at work, a background command running, or a request waiting on a provider limit |
  | **Quiet** | Everything else |

  On a phone this is the difference between a usable session list and an undifferentiated wall of
  titles. The **Needs you** count rides on the tab, so a run blocked on an approval is visible at a
  glance.
- **Approvals in the list.** A call waiting on you gets a **Review** button in its own row: the tool,
  the whole command, why the guard asked, and how long ago, with Deny and Allow. A command too long
  to show whole offers **Open** instead of **Allow**, so you never approve something you cannot read.

<p align="center">
<img src="docs/screenshots/sessions.webp" width="30%" alt="Priority grouping: nothing needs you, one quiet session">
<img src="docs/screenshots/session-health.webp" width="30%" alt="Pi reporting on its own runtime">
<img src="docs/screenshots/session-machine.webp" width="30%" alt="Pi reading the guest's CPU, disk and data folder">
</p>
<p align="center"><sub>Priority grouping on the left; the same Pi session answering questions about the machine it runs on.</sub></p>

### Memory that you control

Save short lessons for a project, a session, PiP, or everywhere. Pi proposes a lesson when you ask,
or when you state a standing rule — and **nothing takes effect until you approve it**. Memory is
stored with the project, not in a model's context window, so it survives across sessions and
providers.

### Other people in the same session

Invite a teammate to watch or steer. You can see who is in the session, take turns driving, queue a
follow-up while someone else holds the wheel, quote replies, or talk in a side chat Pi cannot see.

A session invite limits what someone sees in the app. It does not limit what Pi can reach on the
disk — give steering access only to people you would trust at your keyboard.

### Relay to a chat app

Connect Discord, Slack, Telegram or Matrix to a session from your machine, with no public server to
run. Optional **relay triage** screens messages from unknown senders and holds back any reply that
contains a secret.

### Local classification, no cloud calls

**Pulse Nano** is a ~123 MB ONNX model that runs on the CPU inside the guest. Install it from
**Menu → Providers**. It handles memory suggestions, stuck-loop detection, run outcome labels, relay
screening and PiP session search, entirely offline. Verdicts are visible in **Classifier Hub**. Pick
a cloud model instead if you prefer.

### A UI built for reading agent output

- **Rich replies.** Code blocks carry their language and a Copy button, with offline syntax colours
  for common languages; blocks over 40 lines fold until asked. `html` blocks preview as a live page;
  `diff` and `patch` blocks open in a diff viewer; `svg` blocks draw as images.
- **Artifacts.** Versioned HTML, Markdown and SVG pages open beside the chat. An artifact runs in an
  opaque-origin sandbox, so its scripts cannot reach the app. Any reply can be forked into a git
  worktree for a side experiment.
- **Images inline.** Attached images show as thumbnails, and `![alt](path)` in a reply draws the
  image. A photo taken on the phone — HEIC and HEIF included — is converted to JPEG for the model in
  a worker, with limits that keep a broken or huge file from stalling the server.
- **The launcher.** One search across sessions, actions and themes with fuzzy matching. On a phone
  it opens as a bottom sheet from the **Launcher** tile among the app's places, or the ⌘ button in
  the session search, and it opens without the keyboard so the results stay visible.
- **Peek tiles.** Other sessions' live work shows beside the one you are in, with the command a
  waiting call wants and Allow/Deny right on the tile. On a narrow screen they become a strip under
  the top bar.

### Themes

Three ways to make it yours:

- **Pocket** — the app's own look.
- **Lantern** — a warm dark theme made for reading for hours: one column of about 72 characters,
  tool calls as a single quiet line until opened.
- **Omarchy palettes** — any theme's `colors.toml`, light or dark variants included, plus custom CSS
  themes with their own fonts, images and layout.

Theme folders can bring their own fonts (Geist, Inter, JetBrains Mono, Fira Code, IBM Plex Mono,
Iosevka, and the Nerd Fonts icons prompts and tools print) and their own palette. A theme that
breaks a rule keeps its last good version and tells the owner what and where.

This matters for Android specifically: the app does not pick your colours. It reads them from the
painted page and carries them to the surfaces Android owns — see the theme bridge below.

<p align="center">
<img src="docs/screenshots/themes.webp" width="30%" alt="Appearance sheet listing the built-in and installed themes">
<img src="docs/screenshots/tools.webp" width="30%" alt="The Tools sheet: Launcher, Extensions, artifacts, PiP, peek tiles, MCP, usage">
<img src="docs/screenshots/pip.webp" width="30%" alt="PiP ready to listen">
</p>
<p align="center"><sub>Themes with their own colours, the Tools sheet, and PiP voice input.</sub></p>

### Providers and models

Connect any provider Pi supports, or add an **OpenAI-compatible endpoint** by hand — a name, a base
URL and a key, or **No key** for a local server. Models can be discovered from the endpoint's
`/models` or typed in, each with its own image support, thinking levels, context window and price.
**Refresh models** reloads catalogs from every configured provider without restarting, and running
sessions keep the model they were started with.

### Extensions

Menu → Extensions → **Discover** lists drop-ins from a reviewed index. Each entry states what it can
reach before you install it — the hosts its code names, the keys it reads, the programs it runs, the
files it writes — plus what it declares. Installs are pinned to a commit and checked against a
SHA-256, and arrive turned off. Updates are never automatic and always show a diff first.

Extensions run in the server with your rights, where a guard cannot see their code.

## What the Android shell adds

The web app is the product. The Android side is the part that makes it work on a phone, and stays
out of the way otherwise.

### A theme bridge, not a theme setting

The app does not follow the system night mode and does not use Android dynamic colour. It reads the
palette from the painted web-app background — luminance and CSS tokens — and applies it to every
surface Android owns:

```text
web app CSS tokens ──► PocketBridge.theme()/themeTokens()
                             │
                             ▼
                       PageThemeStore (persisted)
                             │
              ┌──────────────┼──────────────┐
              ▼              ▼              ▼
        launch screen    drawer      system bars
              │              │              │
              ▼              ▼              ▼
   foreground service   notifications   process dialog
```

The active palette survives a full restart, so a cold start does not flash a dark card before a
light page. Change the theme in the web app and the whole shell changes with it.

### A native shell

- **Launch screen.** Material 3 `LinearWavyProgressIndicator` and six real boot steps, with a
  spinner on the step that is actually running.
- **Drawer.** Material 3 `ModalDrawerSheet` with Material Icons, icon-thumb switches, segmented
  controls and 48 dp targets. Live CPU with per-core attribution, memory, storage, battery
  temperature and network throughput, plus a process dialog with the guest's process tree and
  roles, app-data and shared-storage breakdown, and permission status.
- **Motion.** Shared spring and tween tokens so transitions feel like one app, and every click
  effect is a rounded ripple rather than a rectangle.

<p align="center">
<img src="docs/screenshots/drawer.webp" width="30%" alt="Drawer showing runtime health, live telemetry and settings">
<img src="docs/screenshots/drawer-data.webp" width="30%" alt="Backup, restore, app data, permissions and debug sections">
<img src="docs/screenshots/details.webp" width="30%" alt="Details sheet with CPU, per-core load, memory and network charts">
</p>
<p align="center"><sub>Runtime health and live telemetry; data and support; the expanded details sheet.</sub></p>

### Notifications that come from the page

Pi Pocket's own notification stream is relayed into Android notifications, coloured from the active
page palette, with the page's urgency hints. Approvals and finished runs arrive in the shade, so you
do not need the app open to notice one. A foreground service keeps long runs alive and is torn down
with the runtime, so you never get a notification for a server that is gone.

<p align="center">
<img src="docs/screenshots/notification.webp" width="46%" alt="The foreground notification showing server state, CPU, memory, temperature and process count">
</p>
<p align="center"><sub>The foreground notification: uptime, CPU, memory, temperature and process count, with Awake, Restart and Exit.</sub></p>

### Permissions, explained one at a time

First-run onboarding gives each permission its own screen. Every request is user-initiated and
skippable.

| Permission | Why |
|---|---|
| Notifications | Pi events and approvals in the shade |
| All files access | Bind `/storage/emulated/0` at its real path so the agent sees your files |
| Microphone / camera | Voice input and image capture in the web app |
| Battery optimisation exemption | Keep long runs from being frozen |

All-files access is bound at the real shared-storage path; no synthetic mounts are invented.

### Backup, restore and updates

The guest workspace backs up to a single archive and restores from one, with restore guarded against
re-applying an archive that is already in place. The drawer and the web app's own Update sheet both
install the newest release, keeping sessions and app data.

Optional debug logging redacts sign-in tokens, bearer values, secret JSON fields, private IP
addresses and email addresses before a log is written or shared.

## How it works

```text
Android WebView (app WebView or Chrome)
        |
        | http://127.0.0.1:8787
        v
GuestProxy  -- in-process TCP-to-unix-socket bridge, also bound to the LAN for Chrome
        |
        v
Linux guest (in-process native engine, nativeloader-engine AAR)
        |
        v
Node.js + Pi Pocket server + Pi sessions
```

The guest's loopback is not the app's, so the server listens on a unix socket inside the shared
workspace and `GuestProxy` turns it into the loopback TCP the WebView expects. The port is pinned so
WebView storage and signed-in sessions survive restarts.

Browser handoff uses the same server: open it in Chrome through a one-time sign-in link, then return
to the app without losing the page.

## What is different on a phone

Honest limits of the Android build:

- **The built-in browser panel is unavailable.** It needs Chromium, Chrome, Brave or Edge on the
  host, and the Android guest ships none. Pi can still test pages through the artifacts sandbox and
  through tools it runs in the guest.
- **Desktop affordances do not exist.** Tiled windows, `Alt+1…9` session jumps and other keyboard
  shortcuts need a keyboard and a wide window. The phone gets the bottom sheet, the tab strip and
  the drawer instead.
- **One server process owns the database.** Do not run a second Pi Pocket against the same data.
- **Worktrees separate files; they are not a sandbox.** Pi can reach everything your app can, and
  with all-files access that is your shared storage.
- **Extensions run with the app's rights**, where no guard can inspect their code.
- **Pi's own CLI extensions do not run.** Pi Pocket has its own extension API.

## Requirements

**Supported devices**

| | |
|---|---|
| Android version | Android 11 (API 30) or newer |
| CPU architecture | `arm64-v8a` only — 64-bit ARM devices |
| Free storage | Roughly 1.5 GB for the runtime, rootfs and the optional Pulse Nano model |
| Required access | All files access, granted from the first-run sheet |
| Not required | Root, proot, Termux, a second device or a cloud VM |

Every Android phone and tablet sold with a 64-bit ARM chip and Android 11+ is supported, including
arm64 devices that also run 32-bit apps.

**Not supported**

- **32-bit ARM devices (`armeabi-v7a`)** — the Linux engine is built for arm64 only.
- **x86 or x86_64 devices** — this covers most emulators and Chromebooks; there is no x86 build of the
  runtime.
- **Android 10 and older** — the app targets API 30 and up. Older releases required an API-29 storage
  workaround that has been removed.
- **iOS, Windows, macOS and Linux desktops** — this repository is the Android shell only.

**Tested on**

A OnePlus CPH2653 on Android 15. Other arm64 devices running Android 11 or newer should work, but
have not been verified here.

## Build

Requires JDK 21 and an Android SDK with API 37 (compile) and API 36 (target).

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug      # dev.pocketpi.debug, installs beside the release
./gradlew :app:assembleRelease    # dev.pocketpi, signed with the configured keystore
```

The Linux engine arrives as a published AAR, resolved from JitPack:

```kotlin
implementation("com.github.Netsnake-TN:nativeloader-engine:1.0.0")
```

`settings.gradle.kts` limits JitPack to the `com.github.Netsnake-TN` group, so no other dependency
can come from there.

Legacy JNI packaging is required so the engine's binaries are extracted into `nativeLibraryDir`
where they stay executable on target SDK 29+:

```kotlin
android { packaging { jniLibs { useLegacyPackaging = true } } }
```

### Signing

For a stable signing identity set `pocket.keystore.file`, `pocket.keystore.password` and
`pocket.keystore.alias` in the gitignored `local.properties`, or pass them as `-P` Gradle
properties. A release task without them fails immediately instead of falling back to the public
debug key.

On arm64 hosts whose SDK `aapt2` is x86-only, point `android.aapt2FromMavenOverride` at a local
arm64 binary — as a `-P` command-line property, not from `local.properties`, which AGP ignores for
that setting.

### Offline builds

```bash
./gradlew :app:assembleRelease --offline -Pandroid.aapt2FromMavenOverride=/path/to/aapt2
```

## Releases

`.github/workflows/release.yml` builds, signs and publishes the APK:

- Triggered by `v*` or numeric tags, or manually from Actions → release → Run workflow.
- Uses the runner's preinstalled Android SDK plus explicit `sdkmanager` packages rather than a
  third-party SDK-install action.
- Decodes the keystore from `POCKET_KEYSTORE_BASE64` into the runner's temp directory and passes it
  to Gradle as properties, so it never touches the repository.
- Uploads the APK as a build artifact on every run and publishes it on a GitHub release — under the pushed tag, or under `v<versionName>` on a manual run.

Repository secrets required: `POCKET_KEYSTORE_BASE64`, `POCKET_KEYSTORE_PASSWORD`, and optionally
`POCKET_KEY_ALIAS` (defaults to `pocket`).

The app is distributed manually. There is no Play Store listing.

## Project layout

```text
app/                     Android application
  src/main/java/dev/pocketpi/
    Guest.kt             runtime provisioning, server lifecycle, guest state
    GuestProxy.kt        TCP-to-unix-socket bridge
    GuestService.kt      foreground service
    WebActivity.kt       WebView host, permissions, downloads, navigation
    MainActivity.kt      launch screen and handoff
    Notifications.kt     notification channels and posting
    ServerNotification.kt foreground notification with page palette
    NotifStream.kt       relays the page's event stream to Android
    ui/                  drawer, telemetry, process dialog, theming, motion
.github/workflows/       release pipeline
```

## Credits

- [Pi](https://github.com/earendil-works/pi) — MIT-licensed agent harness by Mario Zechner,
  maintained by Earendil.
- [Pi Pocket](https://github.com/TannerMidd/pi-pocket) — independent MIT-licensed project by Tanner
  Midd, inspired by Mario Zechner's Pi app demo. Provides the server and the web experience this app
  wraps.
- [nativeloader-engine](https://github.com/Netsnake-TN/nativeloader-engine) — the in-process arm64
  Linux engine (Apache 2.0) that runs the guest userland and PTY sessions directly in the app
  process.
- [Alpaquita](https://bell-sw.com/) by BellSoft — the glibc userland used inside the guest.
- Material 3 Expressive, Material Icons and Android WebView — the native design and runtime
  foundations.

This project is not affiliated with Earendil or the Pi Pocket maintainers. It packages and adapts
those projects for Android.

## Contributing

Bug reports, suggestions and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Apache License 2.0. Upstream projects and bundled dependencies retain their own licenses.
