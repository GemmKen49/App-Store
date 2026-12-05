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
- **Google Play:** sign in with a spare account's email and AAS token (below).
  Never use your main account. Only free apps, or apps that account already has, can download.
- **Google Play search** reads the public Play website, then looks up names with your account.
- **F-Droid:** indexes are signature checked and cached for six hours. Sync forces a check.
- **GitHub:** the newest stable release with a suitable APK is used. A token is optional.
- **Links:** paste a direct APK link or a page listing APKs. Use the filter to choose a file.
- **Apps you already had installed** from GitHub or a link: use "Link an installed app".

## Getting an AAS token

This needs a computer (or Termux) and the open-source tool
[apkeep](https://docs.rs/crate/apkeep/1.0.0/source/USAGE-google-play.md):

1. Open <https://accounts.google.com/EmbeddedSetup> with the browser's developer tools on the
   Network tab. Sign in with the spare account and accept the terms.
2. In the last request to `accounts.google.com`, copy the `oauth_token` cookie
   (starts with `oauth2_4/`). It works only once.
3. Run `apkeep -e 'spare@gmail.com' --oauth-token 'oauth2_4/...'`.
4. Paste the printed token (starts with `aas_et/`) into OmniStore.

## Limits

No background update checks, silent installs, OBB expansion files, `.apks`/`.xapk` bundles
or private GitHub repositories.
