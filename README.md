# OmniStore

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
- **Google Play:** enter a spare account's email, tap "Sign in with Google", sign in on Google's
  page and tap "I agree". No Google services are needed. Never use your main account.
  Only free apps, or apps that account already has, can download.
- **Google Play search** reads the public Play website, then looks up names with your account.
- **F-Droid:** indexes are signature checked and cached for six hours. Sync forces a check.
- **GitHub:** the newest stable release with a suitable APK is used. Replies are cached for five
  minutes. When rate limited, installs and update checks read the public release page instead
  (without GitHub's file checksum). Signing in raises the limit.
- **Links:** paste a direct APK link or a page listing APKs. Use the filter to choose a file.
- **Apps you already had installed** from GitHub or a link: use "Link an installed app".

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

Tap an app in Search or My apps for its page: uninstall, install or update, changelog, previews
and description. "Share" sends the app's link. The menu has manual download (saves the APK to
Download/OmniStore without installing) and Android's app info for installed apps. The switch
"Include in the nightly check" skips an app at night; "Check now" still includes it.
GitHub previews are the pictures found in the project's README; very long READMEs are shortened.
In the picture viewer: tap hides the controls, pinch or double tap zooms, "Download" saves to
Pictures/OmniStore. Direct links have no changelog, description or previews.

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
