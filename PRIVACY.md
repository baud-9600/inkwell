# Privacy Policy

*Last updated: December 26, 2026*

InkWell is built to respect your privacy. **The developer does not collect, store, sell, or share any personal data.**

## 1. Data We Collect

**None.** InkWell has no user accounts, no analytics, no advertising, no crash reporting, no tracking SDKs, no Google Play Services, and no developer-operated backend server.

## 2. Data Stored Locally on Your Device

To function, InkWell stores the following data strictly in its private on-device app storage (`android:allowBackup="false"` disables Android cloud backups):

- **Catalog & image caches:** Downloaded catalog JSON, app icons, screenshots, ETags, and temporary APK downloads (which can be auto-deleted after install or cleared anytime in Settings).
- **Installed app matching:** Package names, version info, manual app links, and locally computed SHA-256 hashes of installed user APKs so InkWell can detect available updates. This inventory never leaves your device.
- **Preferences & optional GitHub token:** Your sort/filter settings, catalog index URL, custom GitHub repositories, and any optional GitHub personal access token you enter.

You can delete all locally stored data at any time by clearing InkWell's storage in Android Settings or uninstalling the app.

## 3. Third-Party Network Connections

When you browse, check for updates, read community reviews, or download apps, your device connects directly to public third-party hosts:

- **GitHub** (`raw.githubusercontent.com`, `api.github.com`, `github.com`) for the default catalog mirror, GitHub Releases, and custom repos. If you configure an optional GitHub API token, it is sent only to `api.github.com` and stripped before any cross-host redirect.
- **Mudita Forum** (`forum.mudita.com`) for direct-sync fallback, on-demand community reviews, and forum-hosted images.
- **Upstream APK & media hosts** (`f-droid.org`, `codeberg.org`, Play Store / Aurora handoffs, and any third-party URLs listed in the catalog or configured by you).

These third parties receive standard network information (such as your IP address and InkWell's User-Agent header) and are governed by their own privacy policies.

## 4. Android Permissions

- `INTERNET` — Fetch the public catalog, release metadata, reviews, icons, and APKs.
- `REQUEST_INSTALL_PACKAGES` — Hand downloaded APKs to Android's package installer.
- `UPDATE_PACKAGES_WITHOUT_USER_ACTION` — Optional silent updates for InkWell-installed apps on Android 12+ (off by default).
- `REQUEST_DELETE_PACKAGES` — Request uninstall of an app when you tap Delete.
- `QUERY_ALL_PACKAGES` — Detect installed user apps, inspect APK permissions before install, and match updates locally.

## 5. Children, Changes & Contact

InkWell does not knowingly collect personal information from anyone, including children. Updates to this policy are tracked in this repository's git history. Questions or privacy concerns can be opened at <https://github.com/kongeskog/inkwell/issues>.
