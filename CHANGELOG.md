# Changelog

All notable changes to **Boox Calibre Sync** are documented in this file.

## [v0.1.2] - 2026-12-08

### Background Sync & Battery Improvements
- **Zero-network fast-path for background sync**: Periodic background checks now hash NeoReader's local reading state before opening any connection to Calibre, exiting immediately with zero Wi-Fi traffic when nothing has changed.
- **Optional charging-only mode**: Added an **Only sync while charging** toggle under Background Sync for zero battery impact.
- **More reliable scheduling & concurrency safety**: Reconciles `WorkManager` schedule on app startup without resetting the timer, uses `NetworkType.CONNECTED` (so metered Wi-Fi / hotspots work on Wi-Fi-only Boox devices), guards against overlapping manual and background syncs, and requests `POST_NOTIFICATIONS` on Android 13+.
- **Boox App Freeze setup & background sync visibility**: Added an in-app **Background Sync Status & Boox Setup** card in Settings (with live `WorkManager` schedule, battery optimization status, **Allow Background Runs** shortcut, and Boox unfreeze steps), tagged **Last sync** with `Manual` / `Background`, and added full background sync status to the Diagnostics tab and report.
- **Documentation**: Added Onyx Boox Go Color 7 screenshots and a **Background Sync & Onyx Boox App Freeze** guide to `README.md`.

## [v0.1.1] - 2026-12-07

### Improvements & Fixes
- **Library tab detects already-on-device books**: Browsing your Calibre library now recognizes books already on your Boox from NeoReader's local library, Calibre USB `metadata.calibre`, and existing files in your download folder (including after a reinstall), showing **On Boox** and **Open in NeoReader** instead of **Download EPUB**.
- **More accurate book matching**: Prevented title-only false positives when two different authors share a title or short title, scoped app download records to the active Calibre library (with UUID fallback), and skipped stale NeoReader entries whose files were deleted.
- **CI / GitHub Actions**: Upgraded workflow actions (`checkout`, `setup-java`, `setup-gradle`, `upload-artifact`, `action-gh-release`) to Node 24-native versions and added automated release notes with APK checksums.

## [v0.1.0] - 2026-12-07

### Initial Release
- Sync reading progress, read status, and last-read timestamps from Onyx Boox NeoReader to Calibre Content Server custom columns.
- Browse your Calibre library with search, sorting, unread filtering, cover thumbnails, and direct Wi-Fi EPUB downloads into NeoReader.
- Secure HTTPS support with TOFU SHA-256 certificate pinning and Android Keystore-encrypted credentials.
- Pre-sync custom column validation, diagnostics screen, and in-app Calibre setup guide.
