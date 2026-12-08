
# OmniStore

OmniStore is an Android application that allows users to search, download, install, and manage applications from multiple sources, including Google Play, F-Droid, GitHub releases, and direct APK links.

It provides application tracking, version history, manual downloads, and scheduled update checks in one place.

## Table of Contents

- [Features](#features)
- [Supported Sources](#supported-sources)
- [Getting Started](#getting-started)
- [Searching for Applications](#searching-for-applications)
- [Managing Applications](#managing-applications)
- [Installing and Downloading](#installing-and-downloading)
- [Version History](#version-history)
- [Updates and Notifications](#updates-and-notifications)
- [F-Droid Repositories](#f-droid-repositories)
- [Google Play Integration](#google-play-integration)
- [GitHub Integration](#github-integration)
- [Backup and Restore](#backup-and-restore)
- [Settings](#settings)
- [Limitations](#limitations)
- [Troubleshooting](#troubleshooting)

---

## Features

- **Multiple Application Sources:** Search and retrieve applications from Google Play, F-Droid, GitHub, and direct APK links.
- **Application Management:** Track, install, update, reinstall, and uninstall applications.
- **Version History:** Browse available application versions and install older releases.
- **Manual Downloads:** Download APK files without immediately installing them.
- **Scheduled Update Checks:** Automatically check tracked applications for updates.
- **Third-Party Repositories:** Add and manage additional F-Droid repositories.
- **GitHub Authentication:** Authenticate using a Personal Access Token or OAuth Device Flow.
- **Google Play Integration:** Access eligible applications using a separate Google account.
- **Backup and Restore:** Preserve application lists and selected settings.

## Supported Sources

| Source | Functionality |
| --- | --- |
| Google Play | Search and download eligible applications |
| F-Droid | Search and download applications from configured repositories |
| GitHub | Retrieve APK files from stable releases |
| Direct Links | Open APK URLs and webpages containing APK download links |

---

## Getting Started

### Installation Permissions

Before installing applications through OmniStore, Android must allow installations from the application.

1. Open **Settings** in OmniStore.
2. Select **Allow installs**.
3. Enable the requested permission in Android settings.
4. Return to OmniStore.

Android will still request confirmation for every application installation.

### Main Sections

| Section | Description |
| --- | --- |
| Search | Find applications or open direct APK links |
| My apps | View and manage tracked applications |
| Settings | Configure repositories, downloads, authentication, and other preferences |

---

## Searching for Applications

Open **Search** and enter the name of the application you want to find.

### Google Play

Google Play search retrieves information from the public Play Store website before looking up application names using the signed-in account.

Google Play services are not required.

Only free applications or applications already owned by the signed-in account can be downloaded.

See [Google Play Integration](#google-play-integration).

### F-Droid

F-Droid search uses the indexes from configured repositories.

- Repository indexes are signature-checked.
- Indexes are cached for six hours.
- Manual synchronization forces a new index check.

### GitHub

OmniStore retrieves the newest stable GitHub release containing a suitable APK.

GitHub API responses are cached for five minutes.

When the API rate limit is reached, OmniStore falls back to the public release page for installation and update checks. This fallback does not provide GitHub's file checksum verification.

See [GitHub Integration](#github-integration).

### Direct Links

OmniStore supports direct APK URLs and webpages containing APK download links.

1. Copy the APK URL or webpage address.
2. Open **Search**.
3. Paste the link into the search field.
4. Open the resulting application page.

GitHub and web links also support filtering by file name.

---

## Managing Applications

Applications selected from Search or My apps can be opened to view their application pages.

### Application Actions

The available primary actions depend on the application's installation status.

| Application Status | Available Actions |
| --- | --- |
| Not installed | Track and Install |
| Installed | Uninstall and Update/Open |

### Application Menu

The **⋮** menu provides additional application management options.

| Option | Description |
| --- | --- |
| Manual download | Downloads an APK without immediately installing it |
| App info | Displays Android application information |
| Version history | Displays available application versions |
| Reinstall | Reinstalls the application |
| Check for update | Manually checks for available updates |
| Ignore this version | Skips the current version until a newer version appears |
| Link an installed app | Associates an existing installation with OmniStore |
| Remove | Removes the application from the relevant OmniStore list |

### Linking Installed Applications

Applications previously installed from GitHub or direct links can be associated with OmniStore.

1. Open the application's page.
2. Open the **⋮** menu.
3. Select **Link an installed app**.
4. Follow the available application selection process.

### Update All

The **Update all** option queues every available application update.

Updates are processed one at a time, and Android still requires confirmation for each installation.

---

## Installing and Downloading

### Installing Applications

1. Find the application through Search.
2. Open its application page.
3. Tap **Install**.
4. Wait for the download and installation process.
5. Confirm the installation through Android when prompted.

OmniStore uses an Android foreground service to process installations.

Only one installation runs at a time.

If the Android installation confirmation does not appear, tap the corresponding OmniStore notification.

### Manual Downloads

The **Manual download** option downloads an APK file to the device without immediately installing it.

This is useful when you want to keep an APK locally or install it later.

### Interrupted Downloads

OmniStore preserves download progress when the hosting server supports resuming interrupted downloads.

If the server does not support resuming, the download may need to restart.

### Wi-Fi-Only Downloads

The **Wi-Fi only** setting restricts application downloads to Wi-Fi connections.

Paused downloads are retried hourly or when OmniStore is opened again.

---

## Version History

OmniStore allows users to browse available application versions and select older releases when supported by the source.

### Opening Version History

1. Open the application's page.
2. Open the **⋮** menu.
3. Select **Version history**.
4. Browse the available versions.

### Version Grouping

Versions are grouped by their version series.

For example, version series `1.2` may contain:

- `1.2.3`
- `1.2.2`
- `1.2.1`

Tap a version to view its available APK files.

### Supported Sources

| Source | Version Availability |
| --- | --- |
| F-Droid repositories | Up to ten versions |
| GitHub releases | Available releases |
| Webpages | APK files listed on the webpage |
| Google Play | Requires the version code |

### Installing Older Versions

Android normally prevents installing an older application version over a newer installed version.

To install an older version:

1. Uninstall the currently installed application.
2. Return to OmniStore.
3. Open Version history.
4. Select the desired version.
5. Download and install it.

**Warning:** Uninstalling an application deletes its locally stored application data.

### Manual Download vs. Version History

| Feature | Behaviour |
| --- | --- |
| Manual download | Downloads the APK without immediately installing it |
| Version history | Allows version selection and proceeds with downloading and installation |

The **Ignore this version** option skips the currently available version until a newer version appears.

### Application Permissions

F-Droid provides application permission information through repository metadata.

For applications from other sources, download the APK to inspect its permissions separately.

---

## Updates and Notifications

### Nightly Update Checks

OmniStore automatically checks applications in **My apps** for updates at 1:00 AM.

If an application source is unreachable or the device is powered off, OmniStore retries:

- Hourly when an update check cannot be completed.
- Shortly after the device restarts.

When updates are found, OmniStore sends a notification.

**Important:** Scheduled checks only notify users about available updates. They never install applications automatically.

### Background Activity Requirements

For scheduled update checks to work properly:

1. Enable notifications for OmniStore.
2. Open Android's application settings.
3. Locate the battery or background activity settings.
4. Enable **Allow background activity**.

Force-stopping OmniStore cancels scheduled checks until the application is opened again.

### Nightly Check on Wi-Fi Only

The **Nightly check on Wi-Fi only** setting restricts scheduled update checks to unmetered network connections.

| Behaviour | Description |
| --- | --- |
| Unmetered connection available | Scheduled checks can proceed |
| Unmetered connection unavailable | Checks are postponed |
| Retry | OmniStore retries hourly |
| Check now | Bypasses the Wi-Fi-only restriction |
| Application excluded from nightly checks | Remains excluded from bulk checks |

Applications excluded from nightly checks can still be checked individually using **Check for update**.

---

## F-Droid Repositories

OmniStore supports additional third-party F-Droid repositories.

### Adding a Repository

1. Open **Settings**.
2. Navigate to **F-Droid repositories**.
3. Paste the repository address.
4. Save the repository configuration.
5. Synchronize the repository.

Repository addresses ending with `?fingerprint=...` are supported and understood by OmniStore.

### Repository Compatibility

Third-party repositories must publish the current F-Droid index format using `entry.jar`.

Very old repository formats are not supported.

### Repository Verification

OmniStore verifies repository index signatures before using repository data.

Repository indexes are cached for six hours. Manual synchronization forces a new index check.

---

## Google Play Integration

OmniStore supports accessing eligible Google Play applications through a separate Google account.

Google Play services are not required.

### Account Requirements

A separate Google account is strongly recommended. Do not use your primary Google account.

Only the following applications can be downloaded:

- Free applications.
- Applications already owned by the signed-in account.

### Signing In

1. Open the Google Play sign-in option.
2. Enter the email address of your spare Google account.
3. Tap **Sign in with Google**.
4. Complete authentication on Google's sign-in page.
5. Review the requested access.
6. Tap **I agree**.

### Manual AAS Token Authentication

If the in-app Google authentication page is blocked or unavailable, an AAS token can be generated using `apkeep` on a computer.

1. Follow the [apkeep Google Play Usage Guide](https://docs.rs/crate/apkeep/1.0.0/source/USAGE-google-play.md).
2. Generate the required AAS token.
3. Copy the token.
4. Open OmniStore's Google Play authentication settings.
5. Select **Use an AAS token instead**.
6. Paste the generated token.

### Importing Installed Applications

When signed in to Google Play, OmniStore can use the account to match imported installed applications against Google Play.

**Privacy Note:** Application package names are sent to Google for this matching process.

---

## GitHub Integration

OmniStore retrieves suitable APK files from the newest stable GitHub release.

### API Rate Limits

GitHub API responses are cached for five minutes.

When the API rate limit is reached, OmniStore falls back to the public release page for installation and update checks.

This fallback does not provide GitHub's file checksum verification.

Signing in to GitHub increases the available API rate limit.

### Personal Access Token

1. Open [GitHub Personal Access Token Creation](https://github.com/settings/tokens/new).
2. Create a new token.
3. Leave all scopes unselected.
4. Generate the token.
5. Copy the token.
6. Paste it into OmniStore's GitHub authentication settings.

A token without scopes is sufficient for the intended public API access.

### OAuth Device Flow

Alternatively, users can configure GitHub OAuth authentication.

1. Open [GitHub OAuth Application Settings](https://github.com/settings/applications/new).
2. Create a new OAuth application.
3. Enter any application name.
4. Set the homepage URL to your repository's address.
5. Set the authorization callback URL to the same repository address.
6. Enable **Enable Device Flow**.
7. Save the application.
8. Copy the generated client ID.
9. Paste the client ID into OmniStore.

A client secret is not required.

**Note:** Private GitHub repositories are not supported.

---

## Backup and Restore

OmniStore supports backing up and restoring selected application data and settings.

### Backup Contents

| Data | Included |
| --- | --- |
| Tracked application list | Yes |
| Configured F-Droid repositories | Yes |
| Wi-Fi-only download setting | Yes |
| Google Play sign-in information | No |
| GitHub sign-in information | No |
| Authentication credentials | No |

### Restoring a Backup

Restoring a backup only adds entries that are missing.

Existing entries are retained.

Sign-in information is not restored. Users must authenticate again if required.

---

## Settings

The following settings control OmniStore's behaviour.

| Setting | Description |
| --- | --- |
| Allow installs | Enables OmniStore to request application installations through Android |
| F-Droid repositories | Manages additional F-Droid repositories |
| Nightly check on Wi-Fi only | Restricts scheduled update checks to unmetered connections |
| Wi-Fi only | Restricts application downloads to Wi-Fi connections |
| Allow background activity | Android setting required for scheduled background activity |
| Check now | Manually initiates update checks without waiting for the scheduled time |

---

## Limitations

OmniStore has the following limitations:

| Feature | Support |
| --- | --- |
| Silent installations | Not supported |
| Automatic installation of updates | Not supported |
| OBB expansion files | Not supported |
| `.apks` application bundles | Not supported |
| `.xapk` application bundles | Not supported |
| Private GitHub repositories | Not supported |

Android requires user confirmation for every application installation.

---

## Troubleshooting

### Installation Permission Denied

Enable **Allow installs** in OmniStore settings and confirm the permission request through Android.

### Android Installation Prompt Does Not Appear

Tap the corresponding OmniStore installation notification.

### GitHub API Rate Limit Reached

Configure GitHub authentication using a Personal Access Token or OAuth Device Flow.

### F-Droid Repository Cannot Synchronize

Verify the repository address and ensure that it supports the current `entry.jar` index format.

### Nightly Update Checks Do Not Run

Check the following:

- OmniStore notifications are enabled.
- Android's **Allow background activity** setting is enabled.
- OmniStore has not been force-stopped.

### Downloads Remain Paused

Check the Wi-Fi-only setting and ensure that a suitable network connection is available.

OmniStore retries paused downloads hourly or when the application is opened again.

### Older Version Cannot Be Installed

Uninstall the newer application version before installing the older version.

**Warning:** Uninstalling an application deletes its locally stored application data.

### Google Play Authentication Fails

If the in-app authentication page is inaccessible, try generating an AAS token using `apkeep`.

---

## Support and Feedback

If you encounter a problem or have suggestions, report them through the OmniStore GitHub repository.

When reporting an issue, include:

- A description of the problem.
- Steps to reproduce it.
- The affected application or source.
- Relevant error messages.

Do not share authentication tokens, passwords, or other sensitive information in public issue reports.

---

*OmniStore — Application management from multiple sources.*

## Permissions

OmniStore requires the following Android permissions:

| Permission | Purpose |
|---|---|
| `ACCESS_NETWORK_STATE` | View network connection status. |
| `FOREGROUND_SERVICE` | Run foreground services. |
| `FOREGROUND_SERVICE_DATA_SYNC` | Run foreground services for data synchronization. |
| `INTERNET` | Access the internet and download application files. |
| `POST_NOTIFICATIONS` | Display notifications. |
| `QUERY_ALL_PACKAGES` | Query installed applications. |
| `RECEIVE_BOOT_COMPLETED` | Resume scheduled tasks after device startup. |
| `REQUEST_DELETE_PACKAGES` | Request permission to uninstall applications. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Request exemption from battery optimizations. |
| `REQUEST_INSTALL_PACKAGES` | Request installation of downloaded applications. |
| `USE_EXACT_ALARM` | Schedule exact alarms for timed tasks. |
| `WAKE_LOCK` | Keep the device awake while background operations run. |
| `com.personal.omnistore.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Protect dynamically registered, non-exported broadcast receivers. |
