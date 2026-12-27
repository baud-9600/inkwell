# InkWell

An account-free, calm E Ink community app store and auto-updater for the **Mudita Kompakt** (`com.kongeskog.inkwell`).

Zero Mudita account. Zero Google Play Services. Zero proprietary backend. InkWell syncs from an open GitHub-maintained catalog mirror (pulling daily from `forum.mudita.com` Community Apps and merging curated additions from [`catalog/extra-apps.json`](./catalog/extra-apps.json)), with direct Mudita Forum fallback, SHA-256 verification, pre-install permission inspection, and Mudita Mindful Design (MMD).

## Features

- **GitHub-maintained open catalog mirror & curated additions:** Syncs in a single ETag-cached request from `https://raw.githubusercontent.com/kongeskog/inkwell/catalog/index.json` (updated daily via GitHub Actions and immediately whenever [`catalog/extra-apps.json`](./catalog/extra-apps.json) changes on `main`). Add, override, or preserve apps independently of Mudita Forum moderation, point InkWell at any compatible index URL in Settings, or switch back to direct `forum.mudita.com` syncing at any time.
- **Account-free discovery, condensed search & 1-tap installs:** Browse, filter (`MMD`, `Direct`, `OSS`), sort, or jump straight into the condensed search bar (compact top input + tight filter row + 2-line 60dp result rows so 4+ apps remain visible above the soft keyboard) plus a dedicated **Categories** directory.
- **Automatic APK resolution:** Resolves direct `.apk` links, GitHub Releases (`arm64-v8a` / universal asset selection with ETag caching so `304 Not Modified` never burns API quota), F-Droid API v1 packages, and Codeberg Releases. External Play Store links hand off cleanly to Aurora Store if installed or an external browser.
- **Cryptographic installed-app matching & update detection:** Scans installed non-system apps, caches `sourceDir` SHA-256 hashes, and matches pre-existing sideloaded apps via a 4-layer matcher (saved binding → exact SHA-256 → curated/F-Droid/Play package ID → unambiguous label match) with downgrade protection and optional direct GitHub update checks.
- **Know Before You Install transparency:**
  - Verifies SHA-256 on download and halts with an explicit expected-vs-actual mismatch warning dialog if hashes differ (with an explicit override for mutable `/latest/download/` links).
  - Inspects APK permissions via `PackageManager.GET_PERMISSIONS` (`Offline (no Internet permission)` vs concise permission groups).
  - Displays trust badges (`MMD`, `Open Source`, `Developer`, `InkApps`, `Curated`), known issues, inline framed screenshots with explicit `←`/`→` buttons, and on-demand community forum reviews without signing in.
- **Obtainium-lite custom repos:** Add any GitHub `owner/repo` directly on-device in Settings to install and track its releases alongside community apps.
- **Built strictly for E Ink (MMD):** Pure `#000000` / `#FFFFFF`, `0.dp` elevation, strictly zero scroll animations / ripples / overscroll, crisp top 3-tab bar, 1px dotted dividers, monochrome bordered icons, equal-height rows, paged `ScrollList` controls, and throttled download progress redraws (≥5% or ≥500ms).

## Adding Apps to the Catalog

See [`catalog/README.md`](./catalog/README.md). Adding an app requires only editing [`catalog/extra-apps.json`](./catalog/extra-apps.json) on `main`; `.github/workflows/sync-catalog.yml` automatically resolves GitHub/F-Droid/Codeberg releases and republishes `index.json` to the `catalog` branch.

## Privacy & Permissions

InkWell collects no telemetry, requires no login, and talks only to public sources (`raw.githubusercontent.com`, `forum.mudita.com`, `api.github.com`, `f-droid.org`, `codeberg.org`). An optional personal GitHub API token can be entered in Settings to raise GitHub's API limit from 60 to 5,000 req/hr and stays strictly on-device.

| Permission | Why it is needed |
|---|---|
| `INTERNET` | Fetch the public catalog index, release metadata, forum reviews, icons, and APKs. |
| `REQUEST_INSTALL_PACKAGES` | Install downloaded APKs via Android's system package installer (`PackageInstaller.Session` with `FileProvider` fallback). |
| `REQUEST_DELETE_PACKAGES` | 1-tap uninstall from the App Detail and Installed screens. |
| `QUERY_ALL_PACKAGES` | Detect installed sideloaded apps, read versions & permissions, and compute `sourceDir` SHA-256 checksums for update tracking. |

## Building

Requires JDK 17, Android SDK (platforms 31 & 35, build-tools 34.0.0), and system `gradle` (no Gradle wrapper):

```bash
cd inkwell
python3 -m unittest tools/test_sync_catalog.py   # Catalog sync tests
gradle testReleaseUnitTest                       # JVM unit tests
gradle assembleRelease                           # R8-minified release APK -> app/build/outputs/apk/release/app-release.apk
```

For custom release signing, copy `keystore.properties.example` to `keystore.properties` (gitignored). Without it, debug and release both sign with the local debug keystore so builds install cleanly over one another. Never commit `release.keystore`, `keystore.properties`, or `local.properties`.

### Sideloading from WSL2

```bash
adb.exe install -r "$(wslpath -w "$PWD/app/build/outputs/apk/release/app-release.apk")" </dev/null
```
