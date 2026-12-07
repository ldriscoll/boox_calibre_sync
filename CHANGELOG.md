# Changelog

All notable changes to **Boox Calibre Sync** are documented in this file.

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
