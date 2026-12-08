# Boox Calibre Sync

An e-ink optimized Android app built for the **Onyx Boox Go Color 7** (and other modern Boox e-readers) that reads your **NeoReader** reading progress and finished status and syncs them directly back to your **Calibre** library over Wi-Fi.

## Screenshots

| Sync Progress to Calibre | Browse & Download Calibre Library |
| :---: | :---: |
| ![Sync tab showing NeoReader reading progress and Calibre updates](docs/screenshots/sync.png) | ![Library tab showing on-device books, covers, and EPUB downloads](docs/screenshots/library.png) |
| **Sync** — Preview or push NeoReader progress, finished status, and exact `metadata.calibre` matches back to Calibre. | **Library** — Search, sort, and filter your Calibre library with cover thumbnails, **On Boox / Open in NeoReader** detection, and Wi-Fi EPUB downloads. |

| Server & Column Settings | Diagnostics & Setup Guide |
| :---: | :---: |
| ![Settings tab showing HTTPS certificate pinning and library discovery](docs/screenshots/settings.png) | ![Diagnostics tab showing live NeoReader provider inspection and setup guide](docs/screenshots/diagnostics.png) |
| **Settings** — Connect over HTTP/HTTPS with TOFU SHA-256 certificate pinning and tap-to-map custom Calibre columns. | **Diagnostics** — Inspect NeoReader's live `ContentProvider` rows, `metadata.calibre` status, and built-in Calibre setup instructions. |

## How It Works

1. **Browse & download books directly over Wi-Fi:** Use the **Library** tab to search, sort, and filter your Calibre library (with color cover thumbnails on the Boox Go Color 7), download `EPUB` (or other formats) straight into `/Books/Calibre/`, and open them directly in NeoReader.
2. **Reads NeoReader progress locally (no root required):** Queries Onyx's system `ContentProvider` (`content://com.onyx.content.database.ContentProvider/Metadata`) using `com.onyx.READ_APP_DATA` to extract each book's file path, reading percentage/page, reading status (`Unread`, `Reading`, `Finished`), and last read timestamp.
3. **Exact book matching (Wi-Fi downloads & USB transfers):** Tracks every book downloaded from the Library tab locally *and* parses Calibre's `metadata.calibre` file (written by USB **"Send to device"**) for exact 1-to-1 book ID / UUID matching, with normalized Title + Author fallback for manually copied books.
4. **Direct Calibre Content Server sync (no extra backend or plugin needed):** Talks directly to Calibre's built-in Content Server (supporting HTTP Digest and Basic auth), discovers your custom `#...` columns, and updates only changed fields via `/cdb/set-fields/{book_id}/{library_id}`.
5. **Manual + battery-friendly Wi-Fi background sync:** Includes a **Preview** (dry run) button, a **Sync Now** button, and optional `WorkManager` periodic background sync that skips network requests when NeoReader progress hasn't changed (plus an optional **Only sync while charging** mode).

---

## Step 1: Set Up Calibre Desktop

### 1. Create custom columns in Calibre
Calibre does **not** have built-in reading-progress or read-status columns, so every e-reader sync tool (Kobo Utilities, KOReader Sync, Boox Calibre Sync, etc.) stores these in user-created custom columns.

**Any column names work** — if you already have columns like `#percentread`, `#read_progress`, `#lastread`, or `#read`, you do not need to rename them. Just tap **Test Connection & Load Columns** in the app's **Settings** tab to select your existing columns from clickable chips (and leave any column you don't want blank).

If you're creating them fresh, open Calibre on your computer → **Preferences → Add your own columns** → **Add custom column**:

| Purpose | Suggested lookup name *(any name works)* | Column heading | Column type | Notes |
| --- | --- | --- | --- | --- |
| Reading progress % | `progress` *(or `percentread` / `read_progress`)* | `Progress` | `Integers` *(or `Floating point numbers`)* | Stores `0`–`100` (optional display format `{0:d}%`) |
| Read / Finished flag | `read` | `Read` | `Yes/No` | Checked when finished |
| Last read date *(optional)* | `last_read` *(or `lastread`)* | `Last Read` | `Date` | Leave blank in Settings if unused |
| Reading status *(optional)* | `reading_status` | `Status` | `Text, with fixed permitted values` (`Unread,Reading,Finished`) | Leave blank in Settings if unused |

> **Important:** Click **Apply** and **restart Calibre** after creating custom columns so the Content Server loads them (otherwise syncing to a missing column will fail).

#### CLI shortcut (`calibredb`)
Calibre does not allow creating custom columns remotely over the Content Server API (`add_custom_column` is marked `no_remote = True` in Calibre), but while **Calibre Desktop is closed** you can create them locally in one shot:

```bash
calibredb add_custom_column --display '{"number_format": "{0:d}%"}' progress "Progress" int
calibredb add_custom_column read "Read" bool
calibredb add_custom_column last_read "Last Read" datetime

# Optional: reading status enumeration column
calibredb add_custom_column --display '{"enum_values": ["Unread", "Reading", "Finished"]}' reading_status "Status" enumeration
```

*(If your library isn't at Calibre's default path, add `--with-library "/path/to/Calibre Library"` to each command. Then reopen Calibre and start the Content Server.)*

### 2. Enable Calibre Content Server with write access
1. In Calibre Desktop, go to **Preferences → Sharing over the net**.
2. Check **Require username and password to access the Content server**.
3. Open the **User accounts** tab → click **Add user**, pick a username/password, and **check "Allow making changes (write)"** (required so `/cdb/set-fields` is allowed).
4. *(Optional HTTPS)* If you configure SSL/TLS with a self-signed certificate in Calibre's **Advanced** tab, the app supports **SHA-256 certificate pinning** — tap **Test Connection & Load Columns** (or **Inspect & Pin Self-Signed HTTPS Cert**) in Settings to verify the fingerprint and trust only your server's certificate.
5. Return to the **Main** tab and click **Start server** (optionally check **Run server automatically when calibre starts**).
6. Note your server address shown in **Connect/share** (for example, `https://192.168.1.50:8080` or `http://192.168.1.50:8080`).

---

## Step 2: Build & Install on Boox Go Color 7

### Option A: Build locally with Android Studio or Gradle
Requires **JDK 17** and **Android SDK (API 35)**:

```bash
gradle testDebugUnitTest
gradle assembleDebug
```

The APK will be generated at:
`app/build/outputs/apk/debug/app-debug.apk`

Install over USB with ADB or copy the APK to your Boox and open it in the Boox file manager:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Option B: Build automatically with GitHub Actions
Push this repository to GitHub; the included workflow (`.github/workflows/build.yml`) runs the unit tests and uploads `app-debug.apk` as a downloadable build artifact.

---

## Step 3: First-Time Setup on Your Boox

1. Open **Boox Calibre Sync** and go to the **Settings** tab.
2. Enter your Calibre Content Server URL (e.g. `http://192.168.1.50:8080`), Username, and Password.
3. Tap **Test Connection & Load Columns** — the app will list your Calibre libraries and custom `#...` columns as clickable chips.
4. Select your columns (e.g. `#progress`, `#read`, `#last_read`).
5. *(Recommended for USB Send-to-device)* Tap **Pick `metadata.calibre`** and choose `/metadata.calibre` from your Boox internal storage (or grant All Files Access for automatic detection).
6. Tap **Save Settings**.
7. Go back to the **Sync** tab, tap **Preview** to verify matches and pending changes, then tap **Sync Now**!

---

## Background Sync & Onyx Boox App Freeze

By default, Onyx Boox automatically **freezes** third-party apps shortly after you leave them. While an app is frozen, Android's `WorkManager` cannot wake it in the background—so scheduled syncs sit pending until the next time you manually reopen the app.

### How to enable reliable background sync on Boox
1. In **Boox Calibre Sync → Settings → Section 5**, turn on **Periodic background sync (Wi-Fi)**, choose an interval (e.g. every 3h or 6h), and tap **Save Settings**.
2. **Unfreeze Boox Calibre Sync** so Boox doesn't block scheduled jobs:
   - On the Boox **Apps** screen, **long-press** the **Boox Calibre Sync** icon → tap **Unfreeze** *(or open **Apps → Menu (≡) → App Management → Freeze Settings** and disable auto-freeze for **Boox Calibre Sync**)*.
   - On firmware versions with per-app optimization, you can also long-press the icon → **Optimize → Others → Stay active in background**.
3. *(Recommended)* In **Settings → Section 5**, tap **Allow Background Runs** so Android Battery Optimization is set to **Unrestricted** for Boox Calibre Sync.

### Battery impact (why this won't drain your Boox)
- **No persistent background service or wake locks:** Between scheduled runs, the app stays completely stopped (`0%` CPU). Android's `WorkManager` only wakes it briefly when your Boox is already connected to Wi-Fi and battery is not low (e.g., while reading in NeoReader).
- **Keep Boox's sleep Wi-Fi settings untouched:** You do **not** need to keep Wi-Fi turned on while your Boox is asleep.
- **Zero-network fast-path:** Each background wake-up reads NeoReader's local database first (taking milliseconds and zero Wi-Fi traffic) and exits immediately if your reading progress hasn't changed since the last sync.
- **Optional charging-only mode:** For zero battery impact, enable **Only sync while charging** in **Settings → Section 5** so background sync only runs while your Boox is plugged in.

You can verify that background sync is running while the app is closed by checking **Last background check** and **WorkManager** status in **Settings** or the **Diagnostics** tab.

---

## Troubleshooting

Open the **Diagnostics** tab inside the app to inspect:
- Whether `content://com.onyx.content.database.ContentProvider/Metadata` is reachable on your firmware version
- The exact column names and sample rows NeoReader exposes
- Whether `metadata.calibre` was detected and how many books it parsed
- Live `WorkManager` background sync status, battery optimization state, and the timestamp/result of the last background check

You can tap **Copy Report** to export the diagnostics snapshot if your Boox firmware introduces a new column name or progress format.
