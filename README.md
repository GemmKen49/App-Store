# Apps (OmniStore project)

Personal Android app store: Google Play (through gplayapi, as used by Aurora Store) plus
GitHub releases, F-Droid, IzzyOnDroid, custom F-Droid repositories and plain APK links.
For private use only. Keep this repository **private**.

## First-time setup (once)

1. Create a new **private** repository on GitHub and tick "Add a README file".
2. In it choose **Add file → Create new file**, name it `.github/workflows/omnistore.yml`,
   paste the contents of the `omnistore.yml` file and commit.
   The first run fails with "No project yet". That is expected.
3. Recommended: under **Settings → Secrets and variables → Actions** add
   `SIGNING_KEYSTORE_BASE64` and `SIGNING_PASSWORD`. Without them each build has a different
   signature and you must uninstall before installing a newer one.
4. **Add file → Upload files**, upload `OmniStore.zip` as it is, and commit to the default branch.

## Every update

Upload the new `OmniStore.zip` to the repository root. The workflow replaces the project files
with the ZIP contents, deletes the ZIP, commits, tests and builds. Files you added by hand
outside `.github/workflows` are removed unless they are also in the ZIP.

To build by hand: **Actions → OmniStore → Run workflow**.

Download the APK from the finished run, under **Artifacts → OmniStore-apk**.

Workflow files are never changed from the ZIP (GitHub forbids it for the built-in token).
If a run warns that the workflow differs, edit the file on GitHub.

If the push step is refused, set **Settings → Actions → General → Workflow permissions** to
"Read and write".

## Using the app

- **Install permission:** Settings → Allow installs. Android asks you to confirm each install.
- **Google Play:** tap "Sign in with Google", sign in on Google's
  page and tap "I agree". No Google services are needed. Never use your main account.
  Only free apps, or apps that account already has, can download.
- **Google Play search** reads the public Play website, then looks up names with your account.
- **F-Droid:** indexes are signature checked and cached for six hours. Sync forces a check.
- **GitHub:** the newest stable release with a suitable APK is used. Replies are cached for five
  minutes. When rate limited, installs and update checks read the public release page instead
  (without GitHub's file checksum). Signing in raises the limit.
- **Links:** paste a direct APK link or a page listing APKs into Search.
- **Apps you already had installed** from GitHub or a link: use "Link an installed app" in the page menu.

## Updates, downloads and third-party repositories

- **Third-party F-Droid repositories:** Settings → F-Droid repositories. Paste the repository
  address (a "?fingerprint=..." ending is understood). The repository must publish the current
  index format (`entry.jar`); very old ones are not supported.
- **Nightly check:** apps in "My apps" are checked at 1:00. If something is unreachable, or the
  phone was off, it tries again hourly (or shortly after restart). You are notified; nothing
  installs by itself. Turn on notifications and "Allow background activity" in Settings.
  Force-stopping OmniStore cancels the schedule until you open it again.
- **Installs** run in a foreground service, one at a time. Tap the notification if the Android
  confirmation does not appear.
- **Interrupted downloads** keep their progress when the server supports resuming.
- A plain link you linked to an already installed app shows updates only after OmniStore has
  installed it once.

## App pages

Tap an app in Search or My apps to open its page. The two buttons are Track and Install, or
Uninstall and Update/Open. The ⋮ menu holds manual download, app info, version history,
reinstall, check for update, ignore this version, link an installed app and remove.
"Include in the nightly check" skips an app at night; "Check for updates" still includes it.
GitHub previews are the pictures found in the project's README; very long READMEs are shortened.
In the picture viewer: tap hides the controls, pinch or double tap zooms, "Download" saves to
Pictures/AppManager. Direct links have no changelog, description or previews.

- **Links:** paste one into Search to open its page. GitHub and web links offer a file name filter.
- **Version history and manual download:** versions are grouped by series (1.2 holds 1.2.3, 1.2.2, ...); tap a version to see its files. Sources: F-Droid repositories (up to ten versions), GitHub releases, and APKs listed
  on a web page. Google Play needs the version code. Android refuses to install an older version
  over a newer one, so choosing an older version asks for a warning confirmation, then uninstalls the
  app (you confirm in Android's own dialog, and its data is deleted) and installs that version. The
  skipped newer version is ignored until something newer appears.
- **Permissions:** F-Droid lists them; for other sources you can download the APK to read them.

## My apps and settings

- **Update all** queues every available update. Up to three download at once, and Android's confirmation prompts come one at a time while other downloads carry on.
- **Nightly check on Wi-Fi only** (Settings) waits for an unmetered connection, retrying hourly. "Check now" ignores it and skips apps switched off on their own page.
- **Wi-Fi only** applies to app downloads. A paused install is retried hourly or when you open
  OmniStore.
- **Import installed apps** matches your apps against your F-Droid repositories and, when signed
  in, Google Play (package names are sent to Google for this).
- **Back up / Restore** covers the app list, repositories and the Wi-Fi setting, never sign-ins.
  Restoring only adds what is missing.

## Installing files

OmniStore also appears in "Open with" and "Share" for APK and ZIP files. Only a small pop-up shows over the app that sent the file, not the full app. It can be the only
app with the "install unknown apps" permission. A ZIP may hold one APK, a base APK with its
splits (APKS or XAPK style), or several builds, from which the best match for your phone is
chosen. Android's normal installer still asks for confirmation. Game data (OBB) inside XAPK
files is not installed.

## Links, notifications and storage

- **Links:** share a link as text to OmniStore (from a browser, for example) to open its page.
- **Update all** also appears as a button on the "updates available" notification.
- **Signature check:** before installing over an installed app, the APK's signing certificate is
  compared with the installed one. A mismatch stops the install with an explanation instead of
  failing inside Android.
- **Storage** in Settings shows the space used by downloads and cached pictures and clears it.
  Running or paused installs keep their files.
- **Colours** follow your phone's Material You theme on Android 12 and newer.

## App size

Release builds are shrunk with R8 (unused code and resources removed) and only English
translations are kept. If a shrunk build crashes or a screen misbehaves, send me the error and
I will adjust `app/proguard-rules.pro`; setting `isMinifyEnabled = false` restores the old build.

## GitHub sign-in

Either create a token at <https://github.com/settings/tokens/new> with no scopes and paste it, or
use a code: create an OAuth app at <https://github.com/settings/applications/new> (any name;
use your repository's address for both URLs), tick **Enable Device Flow**, and paste the
client ID into OmniStore. No client secret is needed.

## Manual Google token (backup)

If the in-app page is blocked, an AAS token can be made on a computer with
[apkeep](https://docs.rs/crate/apkeep/1.0.0/source/USAGE-google-play.md) and pasted under
"Use an AAS token instead".

## Limits

No silent or automatic installs, OBB expansion files, `.apks`/`.xapk` bundles or private GitHub
repositories.

## Name and package

The app is called **Apps** and its package name is `com.avesdrop.manager`. The source code keeps the
internal namespace `com.personal.omnistore`, and the ZIP and workflow keep the name `OmniStore`, so
uploading works as before. Because the package name changed, Android treats this as a new app: the
old OmniStore stays installed next to it. Use Settings → Back up in the old one and Restore in the
new one, then uninstall the old one.

## F-Droid speed

The repository index is saved on the phone. Searching answers from that copy at once; when it is
older than six hours it is refreshed in the background (at most every 15 minutes), so only the very
first load waits for a download. Long texts (descriptions, changelogs, pictures, permissions) are kept
in a separate file that is read only when an app page opens. A check started by hand on one app
looks at the newest index first. After this update the index is downloaded once more to build the
new files.
