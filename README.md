<p align="center">
  <img src="assets/open-g.png" alt="GLYMIT Open G logo" width="112" height="112">
</p>

<h1 align="center">GLYMIT</h1>

<p align="center">
  <a href="https://github.com/mishalshanavas/GLYMIT/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/mishalshanavas/GLYMIT?label=release&amp;color=da4141"></a>
  <a href="#supported-phones"><img alt="Android 14 and up" src="https://img.shields.io/badge/Android-14%2B-303036"></a>
  <a href="LICENSE"><img alt="MIT license" src="https://img.shields.io/badge/license-MIT-303036"></a>
</p>

<p align="center">
  <strong><a href="https://github.com/mishalshanavas/GLYMIT/releases/latest/download/GLYMIT.apk">Download APK</a></strong>
  &nbsp;·&nbsp; <a href="#getting-started">Getting started</a>
  &nbsp;·&nbsp; <a href="#build-from-source">Build from source</a>
  &nbsp;·&nbsp; <a href="docs/PRIVACY.md">Privacy</a>
  &nbsp;·&nbsp; <a href="docs/ROADMAP.md">Roadmap</a>
</p>

**Check your Codex quota on Android.** GLYMIT shows your short-term and weekly allowances, reset times and saved accounts. On supported Nothing phones, you can also flip the phone to see your quota on the rear Glyph strip.

With **75% left**, the Phone (2a) lights up **18 of 24 segments** on the upper-left arc. The bar shrinks as you use Codex and goes dark when you reach your limit. GLYMIT checks your allowance directly from the phone, even with your laptop closed.

<p align="center">
  <img src="assets/glymit.gif" alt="As the Codex allowance on the laptop drops from 75% to 0%, the upper-left Glyph strip on a face-down Nothing Phone (2a) shrinks from 18 lit segments to none." width="100%">
</p>

## Supported phones

The dashboard works on Android 14 and later. On phones without supported Glyph hardware, GLYMIT refreshes usage while the app is open. You can enable quota alerts in Settings.

The following phones support the optional Glyph display.

| Nothing Phone | Glyph segments |
| --- | ---: |
| (2a) and (2a) Plus | 24 |
| (3a) and (3a) Pro | 20 |

The Phone (2a) is the model tested on hardware so far. GLYMIT targets Android 16, which supports keyless Glyph access on recent Nothing firmware. Android 14 and 15 may require an authorized Nothing SDK key.

## Getting started

1. Install [GLYMIT.apk](https://github.com/mishalshanavas/GLYMIT/releases/latest/download/GLYMIT.apk). You can find the checksum alongside the APK on the [release page](https://github.com/mishalshanavas/GLYMIT/releases/latest).
2. Tap **Sign in with ChatGPT**. Tap **Open OpenAI sign-in** to copy your device code and open the browser. Press and hold the first code box on OpenAI’s page, then tap **Paste**. Return to GLYMIT after approving. You may need to enable device-code sign-in in ChatGPT’s security settings.
3. Swipe to your short window or **Weekly**. To use the lights on a supported Nothing phone, enable **Glyph Interface** in your phone settings. Set the phone face down for half a second and lift it to clear the lights.

> [!IMPORTANT]
> Device sign-in grants a Codex session with broader permissions than viewing usage. Only approve a code you requested on a build you trust. GLYMIT uses the session to read usage and renew credentials. Read the [privacy notice](docs/PRIVACY.md) before signing in.

## Make it yours

Tap the gear icon to open **Settings**. The app remembers your last usage tab when you return.

### Switch accounts

In **Settings → Accounts**, tap **Add account** and approve the device code with the ChatGPT account you want to use. GLYMIT selects it automatically. Tap **Switch** beside a saved account to load its quota. Only the active account supplies usage, alerts and the Glyph display.

**Sign out** removes the active session and its alert history from this phone. Use the remove button beside a saved account to remove it directly. When you sign out of the active account, GLYMIT prefers an available saved session. Display and monitoring preferences apply to all accounts.

### Display and monitoring

**Show remaining** and **Alerts** are available on all phones. Glyph controls appear only on supported devices.

| Setting | What it does |
| --- | --- |
| **Show remaining** | Switch between remaining and used percentages on both the screen and the strip. |
| **Closest to limit** | Let the strip follow the window with the least remaining allowance. |
| **Glyph window** | Choose the strip’s short-term or weekly window when **Closest to limit** is off. Dashboard tabs and widget taps leave this selection in place. |
| **Brightness** | Choose Low, Medium or High for the strip. |
| **Alerts** | Get notified at 80% or 95% used, or when a reset is confirmed. A threshold crossing can pulse the strip three times. |
| **Battery saver** | Let the CPU sleep after 30 seconds locked. A new flip may wait until the phone wakes. |

When you reach a quota limit, the countdown updates every second. Tap the countdown on either usage tab to see the local date and time. The short tab follows the actual window your account reports, such as **5h** or **Daily**.

### Home screen widget

Add **GLYMIT quota** from your launcher and select **Automatic**, **Short-term**, **Weekly** or **Both on wide widgets**. Automatic gives priority to an exhausted window. The widget shows when quota was read and replaces expired values with a waiting state when Android runs the local update. Widget and alert checks continue in the background about every 15 minutes when Android permits.

### App updates

GLYMIT checks GitHub Releases when you open the app. Tap **View update** or go to **Settings → App updates** to check manually. Choose **Download update**. Once it finishes, tap **Install update**, allow GLYMIT to install apps if prompted, and confirm the update in Android’s installer.

### When the strip stays dark

The strip switches off when a reading is missing, reaches its reset time or is two minutes old. It also stays dark at **zero usage**, even when the screen shows 100% remaining, and at **zero remaining** in the default mode.

GLYMIT checks usage once a minute while open or monitoring. On phones with sensors that can’t wake the CPU, locked monitoring can use extra battery. Use **Settings → Glyph monitoring** or tap the **GLYMIT** Quick Settings tile to pause it. Long-press the tile to open the quota dashboard. After a reboot or force-stop, open GLYMIT or tap the tile to resume.

## How it works

GLYMIT is a native Kotlin app built with Jetpack Compose and [Nothing’s Glyph SDK](https://github.com/Nothing-Developer-Programme/Glyph-Developer-Kit). Your phone talks directly to OpenAI. There’s no companion app or relay server.

The client follows the open-source Codex [device login](https://github.com/openai/codex/blob/rust-v0.180.0/codex-rs/login/src/device_code_auth.rs) and [usage requests](https://github.com/openai/codex/blob/rust-v0.180.0/codex-rs/backend-client/src/client/rate_limit_resets.rs). These internal interfaces can change or reject third-party access. GLYMIT uses the percentages returned for your primary and secondary account limits.

Android Keystore protects each saved session with a separate key. GLYMIT remembers the active account across restarts.

## Build from source

Install **JDK 17**, **Android SDK Platform 36** and **Build Tools 35.0.0**. Set `ANDROID_HOME` or put `sdk.dir` in `local.properties`.

```sh
git clone https://github.com/mishalshanavas/GLYMIT.git
cd GLYMIT
./scripts/fetch-glyph-sdk.sh
./gradlew testDebugUnitTest assembleDebug
```

The fetch script downloads Glyph SDK 2.0 from Nothing and verifies its SHA-256 checksum. The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`. If your firmware requires a Glyph key, pass `-PnothingKey=...` to Gradle.

For a signed build, run `./scripts/release.sh` with `ANDROID_HOME` set. The script reads `signing.p12` and `password` from `GLYPH_SIGNING_DIR` or `~/.android/glyphcodex/` and writes the verified APK to `dist/GLYMIT.apk`.

## Contributing

Found a bug or have an idea? [Open an issue](https://github.com/mishalshanavas/GLYMIT/issues/new) or send a pull request. For Glyph issues, include your phone model, Nothing OS version and what happens when you flip the phone. Keep sign-in codes and account details private.

The unit tests cover sign-in with sample responses, quota parsing, flip timing and LED frames. For changes to the lights, try a flip with the screen on, while locked and after switching apps.

## License

GLYMIT is an independent project by Mishal, released under the [MIT license](LICENSE). Nothing distributes the Glyph SDK separately.
