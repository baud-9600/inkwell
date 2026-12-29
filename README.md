# InkWell

An account-free, calm E Ink community app store and auto-updater for the **Mudita Kompakt** (`com.kongeskog.inkwell`).

Zero Mudita account. Zero Google Play Services. Zero proprietary backend. InkWell syncs from an open GitHub-maintained catalog mirror (pulling daily from `forum.mudita.com` Community Apps and merging curated additions from [`catalog/extra-apps.json`](./catalog/extra-apps.json)), with direct Mudita Forum fallback, SHA-256 verification, pre-install permission inspection, and Mudita Mindful Design (MMD).

## Screenshots

Captured directly on a Mudita Kompakt (480×800 E Ink):

| | | |
|---|---|---|
| ![App detail — Level](docs/screenshots/app-detail-level.png) | ![Home](docs/screenshots/home.png) | ![Condensed search](docs/screenshots/search.png) |
| ![Categories](docs/screenshots/categories.png) | ![Installed](docs/screenshots/installed.png) | ![Settings](docs/screenshots/settings.png) |

## Features

- **GitHub-maintained open catalog mirror & curated additions:** Syncs in a single ETag-cached request from `https://raw.githubusercontent.com/kongeskog/inkwell/catalog/index.json` (updated daily via GitHub Actions and immediately whenever [`catalog/extra-apps.json`](./catalog/extra-apps.json) changes on `main`). Add, override, or preserve apps independently of Mudita Forum moderation, point InkWell at any compatible index URL in Settings, or switch back to direct `forum.mudita.com` syncing at any time.
- **Calm 3-tab bottom navigation (`Home` · `Categories` · `Installed`):** Single top header with no stacked bars, defaulting to **Recently updated** (matching the Mudita Forum's live activity order), plus a clean category directory and an **Installed** manager showing updates available, 1-tap Update and Delete actions, and **InkWell** itself for self-updates.
- **Condensed search with persisted filters & sort:** Single-bar search header with an integrated Filter & Sort sheet (`MMD`, `Direct`, `OSS`, and sort options) that persists across closing search and app restarts, with 60dp 2-line result rows so 4+ results remain visible above the soft keyboard.
- **Automatic APK resolution:** Resolves direct `.apk` links, GitHub Releases (`arm64-v8a` / universal asset selection with ETag caching so `304 Not Modified` never burns API quota), F-Droid API v1 packages, and Codeberg Releases. External Play Store links hand off cleanly to Aurora Store if installed or an external browser.
- **Cryptographic installed-app matching & optional automatic updates:** Scans installed non-system apps, caches `sourceDir` SHA-256 hashes, and matches pre-existing sideloaded apps via a 5-layer matcher (saved binding → exact SHA-256 → APK manifest/F-Droid/Play package ID → GitHub/Codeberg repo slug → unambiguous label match) with downgrade protection. Includes an opt-in **Automatic updates** toggle (default **OFF**) using Android 12's `UPDATE_PACKAGES_WITHOUT_USER_ACTION` for silent updates of InkWell-managed apps.
- **Know Before You Install transparency:**
  - Verifies SHA-256 on download and halts with an explicit expected-vs-actual mismatch warning dialog if hashes differ (with an explicit override for mutable `/latest/download/` links).
  - Inspects APK permissions via `PackageManager.GET_PERMISSIONS` (`Offline (no Internet permission)` vs concise permission groups).
  - Displays trust badges (`MMD`, `Open Source`, `Developer`, `InkApps`, `Curated`), known issues, left/right swipeable screenshots (with `←`/`→` controls and prefetching), and on-demand community forum reviews without signing in.
- **Obtainium-lite custom sources:** Link already-installed sideloaded apps directly to **GitHub**, **F-Droid** (1-tap package lookup), or **Codeberg** from **Installed → Other sideloaded apps** (with built-in GitHub repository search), or add custom sources in **Settings → Custom sources** to install and track updates alongside community apps.
- **Built for E Ink (MMD):** Pure `#000000` / `#FFFFFF`, `0.dp` elevation, crisp rounded-square inkwell & quill icon matching Mudita's apps, momentum scrolling with a proportional draggable scrollbar + page chevrons, 1px dotted dividers, equal-height rows, and throttled download progress redraws (≥5% or ≥500ms).

## Adding Apps to the Catalog

See [`catalog/README.md`](./catalog/README.md). Adding an app requires only editing [`catalog/extra-apps.json`](./catalog/extra-apps.json) on `main`; `.github/workflows/sync-catalog.yml` automatically resolves GitHub/F-Droid/Codeberg releases and republishes `index.json` to the `catalog` branch.

## Privacy, Terms & License

InkWell is an independent, unofficial open-source project and is **not affiliated with or endorsed by Mudita Sp. z o.o.** It does not host, audit, or endorse third-party APKs—downloads come directly from upstream sources at your own risk.

- **[Privacy Policy](./PRIVACY.md)** — Zero accounts, zero telemetry/analytics, strictly on-device storage (`android:allowBackup="false"`), direct third-party connections only.
- **[Terms of Use & Disclaimer](./TERMS.md)** — Third-party software disclaimer, AS-IS / no warranty notice, and catalog listing removal/takedown requests.
- **[MIT License](./LICENSE)** — Applies to InkWell's source code (third-party apps and catalog media remain the property of their respective authors).

| Permission | Why it is needed |
|---|---|
| `INTERNET` | Fetch the public catalog index, release metadata, forum reviews, icons, and APKs. |
| `REQUEST_INSTALL_PACKAGES` | Install downloaded APKs via Android's system package installer (`PackageInstaller.Session` with `FileProvider` fallback). |
| `UPDATE_PACKAGES_WITHOUT_USER_ACTION` | Optional silent updates for InkWell-installed apps on Android 12+ when Automatic updates is enabled (default OFF). |
| `REQUEST_DELETE_PACKAGES` | 1-tap uninstall from the Installed and App Detail screens. |
| `QUERY_ALL_PACKAGES` | Detect installed sideloaded apps, read versions & permissions, and compute `sourceDir` SHA-256 checksums for update tracking. |

## Building & Releasing

Requires JDK 17, Android SDK (platforms 31 & 35, build-tools 34.0.0), and system `gradle` (no Gradle wrapper):

```bash
cd inkwell
python3 -m unittest tools/test_sync_catalog.py   # Catalog sync tests
gradle testReleaseUnitTest                       # JVM unit tests
gradle assembleRelease                           # R8-minified release APK -> app/build/outputs/apk/release/app-release.apk
```

For custom release signing, copy `keystore.properties.example` to `keystore.properties` (gitignored). Without it, debug and release both sign with the default debug keystore. Never commit `release.keystore`, `keystore.properties`, or `local.properties`.

Pushing a version tag (`git tag v1.0.0 && git push origin v1.0.0`) triggers `.github/workflows/release.yml` to run unit tests, build and sign `InkWell-<version>.apk`, verify the signature, and attach the APK + `.sha256` to the GitHub Release.

### Sideloading from WSL2

```bash
adb.exe install -r "$(wslpath -w "$PWD/app/build/outputs/apk/release/app-release.apk")" </dev/null
```
