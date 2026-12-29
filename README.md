# GLYMIT

An independent Android app for Nothing Phone (2a), (2a) Plus, (3a) and (3a) Pro. The rear C strip shows **the share of the selected Codex allowance remaining by default**. The front screen shows the percentage and time until reset. There is no PC companion, Termux installation or hosted relay.

## Version 0.7.1

1. Install `GLYMIT.apk` on a compatible Nothing phone. This build targets Android 16 and supports the keyless Glyph interface on recent firmware. Keep your existing installation when upgrading. Turn on Glyph Interface in Nothing settings.
2. Swipe between **Daily**, **Weekly**, and **Accounts**, or tap a bottom tab. Daily uses a 24-hour limit if supplied, otherwise the short rolling window shown on screen. A five-hour percentage is never a sum for the calendar day. Weekly shows the seven-day limit. When a window is missing its page has no percentage and the corresponding lights stay off.
3. Read the [privacy notice](PRIVACY.md). Choose **Accounts → Sign in**. Enter only the code from your own phone on OpenAI’s device page. Return after approving. You may need to enable device-code sign-in in ChatGPT security settings. The app blocks screenshots on account and login pages. The usage dashboard can be captured.
4. Choose **Low**, **Medium** or **High** in **Accounts → Brightness**. The app uses 803, 2000 and 4000 on the SDK scale. Medium is the default. Phone-wide brightness stays unchanged. At 0% all LEDs are off. With remaining selected, an exhausted allowance is dark too.
5. Pick a usage tab and compare it with ChatGPT Settings → Usage. Tap the reset countdown to switch to local date and time. Selecting **Accounts → Refresh** updates on demand. The app checks every minute while active. Stale readings stop driving the lights after two minutes or at reset.

## Accounts controls

- Show remaining applies to the screen and rear strip. Disable it to display usage instead. The short tab takes its name from the actual window, such as 5h. Accounts lists both available windows with remaining percentages and reset times.
- Closest to limit makes the Glyph follow the fresh window with least remaining quota. Manual tabs still let you inspect each window.
- Battery saver stops keeping the CPU awake for new flips after 30 seconds locked. Lift a face-down phone to finish its display. Pocket protection requires a nearly level phone for 1.2 seconds. This filters many accidental flips but cannot identify every pocket.
- Enable 80% and 95% alerts to get notifications when a new reading crosses a chosen usage threshold. An active bar pulses three times on the next face-down display within two minutes. Reset notifications require a later reset timestamp after the previous reset passes. Allow Android notifications for alerts.
- Seven-day history shows the highest usage observed across the two allowances for each local day. Recording starts at the next successful refresh. Missing days show a dash. Turning it off or signing out erases the chart.

## Background monitoring

Monitoring starts when you open the app with a connected account. Select Daily or Weekly, then press Home, switch apps, or lock the phone. The last selected usage window stays active. Place the phone face down for half a second to see the bar. Lifting clears the lights. Zero, missing, expired and stale readings leave the strip off.

Use **Accounts → Add Quick Settings tile** and accept Android’s prompt, or add **GLYMIT** in Quick Settings → Edit. Tap the tile to turn monitoring off or on. You can also use **Accounts → Glyph monitoring**. The setting survives reopening the app. If Android needs a visible app to start the service, the tile opens GLYMIT. If you allow notifications, the service notification also includes a Stop button. The app never needs permission to read other apps’ notifications.

The service checks Codex once a minute during normal operation. If rate limited, it pauses automatic and manual checks. If session renewal is rejected, monitoring stops. Open Accounts and sign in again to resume. It can keep running after dismissing the app from Recents. Android may interrupt it for battery or network reasons. After reboot or force-stop, open the app again or tap the tile. There is no boot receiver.

Android controls screen timeout and locking. On the test Phone (2a), the motion sensors cannot wake the CPU. The service renews a time-limited CPU wake lock while the screen is off and the selected window has fresh, positive usage. At zero or when readings expire, the service releases that lock. Android may delay the next refresh during sleep. This can use significant battery over long periods. Switch monitoring off when you don’t need it. The app has no device-admin or forced-lock feature.

## Compatibility and account access

- Uses [Nothing's Glyph SDK](https://github.com/Nothing-Developer-Programme/Glyph-Developer-Kit) 2.0, downloaded from Nothing into `app/libs`. The manifest keeps NothingKey metadata with an empty default. Nothing documents keyless access starting with Android 16 for apps targeting that version. Android 14 and 15 may require an authorized key supplied at build time with `-PnothingKey=...`. Only Phone (2a) has been used for hardware testing.
- [OpenAI's Codex device sign-in](https://learn.chatgpt.com/docs/auth?surface=cli) grants a Codex session with broader permissions than viewing usage. Only approve this if you trust this build. The app uses the session for usage and token refresh only. It never reads conversations or starts tasks. Session data is encrypted with an Android Keystore key, stored outside backup, and removed by **Accounts → Sign out**. Local sign-out does not revoke other sessions.
- The standalone Kotlin client follows the [device login](https://github.com/openai/codex/blob/rust-v0.180.0/codex-rs/login/src/device_code_auth.rs) and [usage requests](https://github.com/openai/codex/blob/rust-v0.180.0/codex-rs/backend-client/src/client/rate_limit_resets.rs) of OpenAI's open-source Codex client. These are internal interfaces. Third-party access is unverified and can change or be refused. Usage is read from the primary and secondary account windows, excluding add-on buckets. No API key, usage scraping, or estimated percentage is used.

## Build and verify

Use JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Set ANDROID_HOME or put sdk.dir in local.properties. Run from the project root. Fetch the pinned Nothing SDK before building. The [MIT license](LICENSE) covers GLYMIT source code. The SDK comes separately from Nothing.

```sh
scripts/fetch-glyph-sdk.sh
./gradlew testDebugUnitTest assembleDebug
```

The test APK is at `app/build/outputs/apk/debug/app-debug.apk`. For distribution build and sign a release with a private signing key. Keep that key to install future upgrades over your existing APK.

Unit tests cover fixture-based login, token refresh, quota parsing and expiry, sensor timing, monitoring state, refresh timing, brightness presets, and the SDK's channel frames. A real phone is required to verify registration, competing system effects, LED orientation, screen-off behavior, and live sign-in. Check with a real account that locking while face down maintains the lights and lifting clears them. Confirm switching apps keeps monitoring active, the tile turns it off and on, and app updates preserve sign-in and preferences. Use the unit tests for exact segment counts across both strip sizes.

Before distributing publicly, verify support for third-party use of the sign-in and usage interfaces, review Android foreground-service and battery requirements, and publish a privacy notice with the distributor’s contact details. No store submission is part of this build.

### Rebuild the signed APK

Run `scripts/release.sh` with Python 3, JDK 17, Android SDK 36 and Build Tools 35.0.0 installed. Set `ANDROID_HOME` to the SDK path. The script expects a private signing key named `signing.p12` and its password in a file named `password` in `$GLYPH_SIGNING_DIR`. The default is `~/.android/glyphcodex/` on this PC. Keep these files private and backed up outside the project. The same signing key is required for updates.

On this PC use `GRADLE_CMD=glyph-gradle scripts/release.sh --offline` for low-priority builds. The script runs tests and release lint, checks the signed package and verifies the signing certificate against any existing APK before replacing it.

### Publish a GitHub release

Once the version bump has merged into `main`, run **Publish signed APK** from GitHub Actions on `main`. The workflow runs unit tests and Android lint, verifies the signing certificate, and publishes the APK and its SHA-256 checksum under the app version. Each version gets one release.
