# GLYMIT privacy notice

GLYMIT is an independent Android client. It shows the share of your Codex allowance used on your screen and, when enabled, on the rear lights of a compatible Nothing phone.

## Sign-in and requests

Sign-in opens OpenAI in your browser. Approving the device code grants a Codex session with broader access than reading usage. Only approve a code you requested on a build you trust. GLYMIT sends authentication requests to auth.openai.com and requests quota information from chatgpt.com. Requests include the credentials needed for that operation, an account identifier when available, the app version and normal network information such as your IP address. OpenAI handles these requests under its own [privacy policy](https://openai.com/policies/privacy-policy/).

GLYMIT uses the session to read usage and renew credentials. It does not read chats, upload files, run tasks or send data to a developer server. This build includes no advertising, analytics or crash reporting service.

## Data on your phone

- Credentials and the account identifier are encrypted using a key held by Android Keystore. The session file is stored outside Android backups.
- Current percentages and reset times are kept in memory. The app saves settings and each allowance’s peak usage and reset timestamp locally to avoid repeated alerts. Optional history stores daily peak usage for seven days. Turning history off erases the chart. Signing out removes both chart and alert records.
- Orientation readings are processed on the phone to detect flips. The app does not save a movement history. It sends light levels to the Nothing system service.
- Android may show notifications including usage thresholds and reset alerts if you allow them. GLYMIT has no permission to read other apps’ notifications. The rear bar can reveal approximate usage to nearby people while your screen is locked.

## Your controls

Disable monitoring in Accounts or Quick Settings to stop background polling, motion detection and light control. Opening the dashboard still refreshes usage. Sign out in Accounts to remove the local session and clear usage from the app. This does not revoke sessions elsewhere. Clearing app storage also removes local preferences.
