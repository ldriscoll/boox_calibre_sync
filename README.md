# Boox Calibre Sync

An e-ink optimized Android app built for the **Onyx Boox Go Color 7** (and other modern Boox e-readers) that reads your **NeoReader** reading progress and finished status and syncs them directly back to your **Calibre** library over Wi-Fi.

## How It Works

1. **Browse & download books directly over Wi-Fi:** Use the **Library** tab to search, sort, and filter your Calibre library (with color cover thumbnails on the Boox Go Color 7), download `EPUB` (or other formats) straight into `/Books/Calibre/`, and open them directly in NeoReader.
2. **Reads NeoReader progress locally (no root required):** Queries Onyx's system `ContentProvider` (`content://com.onyx.content.database.ContentProvider/Metadata`) using `com.onyx.READ_APP_DATA` to extract each book's file path, reading percentage/page, reading status (`Unread`, `Reading`, `Finished`), and last read timestamp.
3. **Exact book matching (Wi-Fi downloads & USB transfers):** Tracks every book downloaded from the Library tab locally *and* parses Calibre's `metadata.calibre` file (written by USB **"Send to device"**) for exact 1-to-1 book ID / UUID matching, with normalized Title + Author fallback for manually copied books.
4. **Direct Calibre Content Server sync (no extra backend or plugin needed):** Talks directly to Calibre's built-in Content Server (supporting HTTP Digest and Basic auth), discovers your custom `#...` columns, and updates only changed fields via `/cdb/set-fields/{book_id}/{library_id}`.
5. **Manual + optional Wi-Fi background sync:** Includes a **Preview** (dry run) button, a **Sync Now** button, and optional `WorkManager` periodic background sync constrained to Wi-Fi + healthy battery.

---

## Step 1: Set Up Calibre Desktop

### 1. Create custom columns in Calibre
Open Calibre on your computer → **Preferences → Add your own columns** → **Add custom column**:

| Purpose | Lookup name | Column heading | Column type |
| --- | --- | --- | --- |
| Reading progress % | `progress` | `Progress` | `Integers` (or `Floating point numbers`) |
| Read / Finished flag | `read` | `Read` | `Yes/No` |
| Last read date *(optional)* | `last_read` | `Last Read` | `Date` |
| Reading status *(optional)* | `reading_status` | `Status` | `Text, but with a fixed set of permitted values` (`Unread,Reading,Finished`) |

Restart Calibre after creating the columns. *(You can use any existing custom column names—the app lets you pick them directly from your library.)*

### 2. Enable Calibre Content Server with write access
1. In Calibre Desktop, go to **Preferences → Sharing over the net**.
2. Check **Require username and password to access the Content server**.
3. Open the **User accounts** tab → click **Add user**, pick a username/password, and **check "Allow making changes (write)"** (required so `/cdb/set-fields` is allowed).
4. Return to the **Main** tab and click **Start server** (optionally check **Run server automatically when calibre starts**).
5. Note your server address shown in **Connect/share** (for example, `http://192.168.1.50:8080`).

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

## Troubleshooting

Open the **Diagnostics** tab inside the app to inspect:
- Whether `content://com.onyx.content.database.ContentProvider/Metadata` is reachable on your firmware version
- The exact column names and sample rows NeoReader exposes
- Whether `metadata.calibre` was detected and how many books it parsed

You can tap **Copy Report** to export the diagnostics snapshot if your Boox firmware introduces a new column name or progress format.
