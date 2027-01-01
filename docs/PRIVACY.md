# GLYMIT privacy notice

GLYMIT is an independent Android client. It shows the share of your Codex allowance used on your screen and, when enabled, on the rear lights of a compatible Nothing phone.

## Sign-in and requests

Sign-in opens OpenAI in your browser. Approving the device code grants a Codex session with broader access than reading usage. Only approve a code you requested on a build you trust. GLYMIT sends authentication requests to auth.openai.com and requests quota information from chatgpt.com. Requests include the credentials needed for that operation, an account identifier when available, the app version and normal network information such as your IP address. OpenAI handles these requests under its own [privacy policy](https://openai.com/policies/privacy-policy/).

GLYMIT uses the session to read usage and renew credentials. It does not read chats, upload files, run tasks or send data to a developer server. This build includes no advertising, analytics or crash reporting service.

## Data on your phone

- Each account has a separate encrypted session outside Android backups. Android Keystore holds its key. The session includes credentials, account identifiers and the email address when provided. GLYMIT uses the email to identify the account in the dashboard and Settings.
- A local index uses random identifiers to remember saved accounts and the active selection. Only the active account is polled. Switching clears the previous reading, lights and quota notifications.
- The home screen widget uses a local cache of the active account’s quota percentages, window labels, reset times and last fetch time. Switching accounts clears the prior account’s cache. The widget displays quota on your home screen.
- Display settings are shared. Each account has separate peak usage and reset timestamps to avoid repeated alerts. Signing out removes that account’s records.
- Only supported Nothing phones use orientation readings to detect flips during Glyph monitoring. The app processes motion on the phone, keeps no movement history and sends light levels to the Nothing system service.
- Android may show notifications including usage thresholds and reset alerts if you allow them. GLYMIT has no permission to read other apps’ notifications. The rear bar can reveal approximate usage to nearby people while your screen is locked.

## Your controls

On supported Nothing phones, disable Glyph monitoring in Settings or Quick Settings to stop motion detection, light control and the associated quota checks. On all phones, the dashboard refreshes usage while open. An installed quota widget or enabled quota alerts can also trigger background quota checks. Sign out or remove a saved account in Settings to remove its session from this phone. Other saved accounts and sessions elsewhere stay signed in. Clearing app storage removes all local sessions and preferences.
