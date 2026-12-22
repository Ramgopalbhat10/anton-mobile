# Anton for Android

A minimal, linear Android client for [Anton](https://github.com/Ramgopalbhat10/anton-v2) — the personal coding agent. Kotlin + Jetpack Compose, designed to Anton's own design language (canvas `#0A0A0B`, accent `#3FB6D8`, Geist typography, hairline borders, small radii).

## Design kit

The UI mirrors the web app's shadcn components without pulling in a UI library (release APK under 2 MB). The full reference (colours, type, spacing scale, components, icons, size budget) is in [docs/design/mobile-design-kit.md](docs/design/mobile-design-kit.md).

- `ui/theme/Theme.kt` — Anton tokens, the `Space` spacing scale, plus the shadcn aliases the web maps onto them (`popover`, `input`, `ring`), Geist + Geist Mono (variable TTFs, Latin subset, ~67 KB in the APK; OFL, see `licenses/`), and a press highlight that replaces Material's ripple.
- `ui/theme/Lucide.kt` — the lucide icons the web uses, as small stroke vectors (no icon library).
- `ui/components/Components.kt` — card, button variants, input with focus ring, select trigger, switch, badge, list rows, segmented control, composer.
- `ui/components/Overlays.kt` — anchored dropdown/popover with menu items, searchable select (combobox), and the bottom sheet every picker and form uses.

## Screens

- **Tasks** — one list grouped by state (Needs you / Working / Queued / Review / Idle / Done), real state glyphs, segmented filter.
- **Thread** — user bubbles, markdown replies, collapsed step trace, inline ask/plan cards, composer whose send button becomes Stop while the sandbox is live.
- **New task** — bottom sheet: repo, branch, prompt, model, Plan-first.
- **Project** — coordinator card + threads in the same row anatomy.
- **Home** — what waits on you as a stack of cards you answer or approve, what runs now, a recap of today, this week or this month, and the skills that shipped. Settings opens from its gear.
- **Pull request** — checks, description, commits, discussion and diff, the bugs reviews found with Fix, Fixed and Invalid, and a merge you confirm.
- **Inbox** — questions, plans, approvals and finished work by day; answers, approvals and Run/Send in place.
- **Settings** — server URL, Cloudflare Access service-token pair, notifications, default model, Plan first.

Deliberately out of scope on mobile: terminal, live browser/computer, editor pane, automations editor, connectors/subscriptions/plugins.

## Server side

The app reads through `GET /api/mobile/*` on anton-v2 (branch `devin/mobile-api-facade`):

| Endpoint | Returns |
|---|---|
| `GET /api/mobile/sessions` | Trimmed session rows for the list |
| `GET /api/mobile/sessions/:id` | Session + waiting + subagent runs + PR + now, one call |
| `GET /api/mobile/sessions/:id/messages` | Transcript normalized from the flue agent router |
| `GET /api/mobile/spaces[/:id]` | Projects and their threads |
| `GET /api/models` | Model picker data, which models are turned on, and Auto's roles |

Sending stays on `POST /api/agents/coder/:id` (budget checks + priming run there); live updates ride the same `GET /api/events` SSE stream; attachments upload to `POST /api/sessions/:id/attachments`.

The project/coordinator feed observes JSON SSE invalidations while its screen is started, refetching sessions on creation rather than treating a change event as a session object. Reconnects also invalidate the list. While a coordinator reply is in flight, the visible screen polls just its transcript every 2 seconds (the coarse stream does not carry reply tokens); a full reload every 16 seconds covers silent stream loss. Backgrounding or leaving the screen stops this observer. Creation entries are live cards: current state, bounded question/reply, PR/check chips, plus native next steps (Answer, Review changes, Open PR, Stop, View thread as appropriate); tapping a card or a link in it opens the thread. Review changes opens the native Changes view; Stop aborts the reply, not the task. Later lifecycle reports alone default to title/status: tap to expand their historical Markdown question/body preview, then tap the preview to open the thread. The feed scrolls to the newest message whenever the transcript changes.

## Auth

The server sits behind Cloudflare Access. The app sends a **Service Token** only to the configured server's exact origin (scheme, host, and port), including the SSE stream and uploads. External artifact URLs are fetched without these credentials; redirects are checked on every network hop:

```
CF-Access-Client-Id: …
CF-Access-Client-Secret: …
```

Create the token in Zero Trust → Access → Service Auth → Service Tokens, and add a Service Auth policy allowing it on the application's Access app. Enter the pair once in the app's Settings (kept in the app's private storage, never backed up; rotate from the dashboard if the phone is lost). Browsers keep their email+OTP flow untouched.

## Artifact downloads

Artifact downloads use Android's system **Save as** document picker on every supported version, including Android 8 and 9. Choose the destination (for example Downloads); no broad storage permission is needed. Cancelling the picker does not download a file, and a save is reported only after the destination stream closes successfully.

## Build

### Toolchain

- JDK **17** (`java -version`)
- Android SDK command-line tools, **platform 35**, and **build-tools 34.0.0**
- Gradle **8.11.1**, downloaded and checksum-verified by the checked-in wrapper
- AGP **8.7.3** and Kotlin **2.0.21**, pinned in `gradle/libs.versions.toml`

Android Studio is optional. For a headless Linux sandbox, install JDK 17 and extract the [Android SDK command-line tools](https://developer.android.com/tools/sdkmanager) into `$ANDROID_HOME/cmdline-tools/latest`, then run:

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 # adjust for your JDK installation
export ANDROID_HOME=/opt/android-sdk             # adjust for your SDK installation
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
sdkmanager --licenses
sdkmanager "platforms;android-35" "build-tools;34.0.0" "platform-tools"
./gradlew :app:assembleRelease --max-workers=2
```

Alternatively, set `sdk.dir=/absolute/path/to/android-sdk` in the ignored `local.properties`. The wrapper scripts and JAR are included; no system Gradle installation is needed.

### APK variants and signing

- `./gradlew :app:assembleDebug` produces a debug-signed APK at `app/build/outputs/apk/debug/app-debug.apk`. This variant includes development tooling and is **not** the small distribution artifact.
- `./gradlew :app:assembleRelease` enables R8 minification and resource shrinking, producing `app/build/outputs/apk/release/app-release-unsigned.apk`. Measure the **signed release APK** when checking that it stays under **2 MB**; the exact size depends on the source and toolchain.

Release signing is deliberately not configured with a checked-in key. To create an installable sandbox build, generate a local test key outside the repository and sign the optimized APK:

```sh
# Test key only; do not use this public password/key identity for production releases.
keytool -genkeypair -keystore /tmp/anton-sandbox.p12 -storetype PKCS12 \
  -storepass android -keypass android -alias anton-sandbox -keyalg RSA \
  -keysize 2048 -validity 3650 -dname "CN=Anton Sandbox"
"$ANDROID_HOME/build-tools/34.0.0/zipalign" -f -p 4 \
  app/build/outputs/apk/release/app-release-unsigned.apk /tmp/anton-aligned.apk
"$ANDROID_HOME/build-tools/34.0.0/apksigner" sign \
  --ks /tmp/anton-sandbox.p12 --ks-key-alias anton-sandbox \
  --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled false --v4-signing-enabled false \
  --out /tmp/anton-release.apk /tmp/anton-aligned.apk
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose /tmp/anton-release.apk
"$ANDROID_HOME/build-tools/34.0.0/zipalign" -c -v 4 /tmp/anton-release.apk
```

Keep a real release keystore securely outside the repository and reuse it for updates. A sandbox-key APK cannot update an existing installation signed with another key. The tracked `.idsig` file is not an APK and is not used by this build.

### Checks

```sh
./gradlew :app:testDebugUnitTest :app:verifyPaparazziDebug :app:lintRelease --max-workers=2
```

Paparazzi runs the UI snapshot tests on the JVM, without an emulator. Snapshot references live in `app/src/test/snapshots/`; do not overwrite them just to make a failing verification pass.

## Notifications

Notifications arrive through [UnifiedPush](https://unifiedpush.org): install a distributor app such as ntfy, then turn on **Settings › Notifications on this phone**. The app speaks the protocol itself (`push/`), registers its endpoint with `POST /api/push/devices` like a browser, and decrypts each Web Push message on the phone, so the push service only carries ciphertext. A notice opens its task through `anton://task/<id>`. Whether finished tasks notify too is one server-wide choice, shared with the web.

## Not yet wired

- Room offline cache — currently the list refetches on SSE signals; cache lands when the DTOs settle.
