# Log Manager (Logbook)

A full-featured **Android** log management application and embedded **Ktor Web Dashboard** designed to share the same backend and data model as the **Logbook Personal CMS** (`Supabase PostgreSQL` via `SECURITY DEFINER` RPCs) while also supporting fast, offline-first **Local SQLite** storage.

## 🚀 Features

### Native Android App
- **Modern Material 3 UI**: Built completely with **Jetpack Compose** and edge-to-edge layouts.
- **Dual Storage Engine**: Seamlessly switch between **Local SQLite (Room)** for offline use and **Supabase Cloud (PostgreSQL)** backed by the shared CMS RPC layer.
- **Live Connectivity & Error Detection**: Verifies internet availability and active Supabase cloud sessions before switching or querying; surfaces clear offline/connection errors with **Retry** and **Switch to Local** actions.
- **Bidirectional Sync**: Sync categories, tags, and logs between Local SQLite and Supabase Cloud.
- **Tagging & Categorization**: Organize logs with custom-colored **Categories** and many-to-many **#Tags** (replacing legacy log levels), plus **Pinning** for important entries.
- **Search & Filtering**: Search across messages, categories, and `#tags`, and filter by pinned state, file attachments, tag, category, or date range.
- **Statistics Dashboard**: View total logs, tag distribution, category breakdown, and daily activity.
- **Closed Public Registration**: Public sign-up is disabled (`admin`-managed local accounts for SQLite; Supabase CMS-managed accounts for cloud mode) with support for forced password updates on first sign-in.

### Embedded Web Server (`Logbook` Dashboard)
- **Built-in Ktor Server**: Start/stop an HTTP + SSE server directly from the app (`http://<device-ip>:8080`).
- **Logbook Web UI**: Dark-themed workspace with a collapsible sidebar (**All Logs**, **Pinned**, **Statistics**, **Categories**, **Tags**), inline filter bar (`/` shortcut, category filter, date picker, pinned toggle), server-side pagination, and bulk pin/delete actions.
- **Multilingual / RTL Support**: Automatic bidirectional text layout (`dir="auto"`) and Persian-friendly typography across table rows, mobile cards, and modals.
- **Analytics & Themes**: Interactive **Chart.js** charts (by tag, category, and day) and switchable UI themes.
- **Import / Export & Attachments**: Import and export logs in **JSON** and **CSV** formats, and manage local file attachments.

## 🔐 Backend & Security Architecture (Supabase CMS RPCs)

Direct client-side `.from("...")` table access is intentionally **not used**. All cloud authentication and CRUD operations communicate through the production CMS `SECURITY DEFINER` PostgreSQL RPC functions using session tokens stored locally in **DataStore**:
- **Auth & Sessions**: `lb_login`, `lb_me`, `lb_logout`, `lb_change_password`
- **Workspace & Data**: `lb_get_workspace`, `lb_create_log`, `lb_update_log`, `lb_delete_log`, `lb_toggle_pin`
- **Categories & Tags**: `lb_create_category`, `lb_update_category`, `lb_delete_category`, `lb_create_or_get_tag`, `lb_update_tag`, `lb_delete_tag`
- **Import / Export & Tokens**: `lb_import_logs`, `lb_export_logs`, `lb_list_api_tokens`, `lb_create_api_token`, `lb_delete_api_token`

## 🛠 Tech Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose (Material Design 3) + Navigation Compose
- **Local Persistence**: Room (with KSP) & DataStore Preferences
- **Cloud Backend**: Supabase Kotlin SDK (`supabase-kt` Postgrest) + Ktor CIO Client
- **Embedded Web Server**: Ktor Server (`CIO`, `Sessions`, `SSE`, `ContentNegotiation`)
- **Web Frontend**: Vanilla HTML/CSS/JS + Chart.js
- **Architecture**: MVVM (`ViewModel` + `StateFlow`) + Repository Pattern
- **Serialization & Security**: `kotlinx.serialization`, Gson, BCrypt (`jbcrypt`), Secrets Gradle Plugin

## 🚦 Getting Started

1. **Clone the repository**:
   ```bash
   git clone https://github.com/CodeNameAmir/AALMS.git
   ```
2. **Configure Supabase Secrets**:
   - Set `SUPABASE_URL` and `SUPABASE_KEY` (publishable/anon key) in the **Secrets panel** (or `.env`, using `.env.example` as reference). Never commit real keys or `service_role` secrets.
3. **Build & Run**:
   - Open the project in Android Studio and run the `app` configuration on an Android device or emulator, or run unit tests with `./gradlew :app:testDebugUnitTest`.
4. **Access the Web Dashboard**:
   - Sign in on the Android app and tap the **Play** button in the top bar to start the embedded server.
   - Open the displayed URL (e.g., `http://192.168.1.10:8080`) in a browser on the same network.

## 📦 Automated Releases (CI/CD with GitHub Actions)

This repository includes a GitHub Actions workflow (`.github/workflows/release.yml`) that runs unit tests, builds a signed Release APK, verifies its signature and SHA-256 checksum, and publishes a GitHub Release automatically whenever a version tag (`v*`, such as `v1.0.0`) is pushed.

### 1. Create a Permanent Release Keystore

Generate a single release keystore **once** on your local machine and keep it backed up securely. Using the same signing key for all releases ensures future APK versions can be installed as updates over previous versions. **Never commit `.jks` or `.keystore` files to Git.**

```bash
keytool -genkeypair \
  -v \
  -keystore aalms-release.jks \
  -alias aalms_release \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

Encode the keystore file to Base64 (single-line) so it can be stored in GitHub Secrets:

- **Linux / macOS**:
  ```bash
  base64 -w 0 aalms-release.jks   # Linux
  base64 -i aalms-release.jks | tr -d '\n'   # macOS
  ```
- **Windows (PowerShell)**:
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("aalms-release.jks"))
  ```

### 2. Configure GitHub Actions Secrets

In your GitHub repository, go to **Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret Name | Value | Required |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded contents of `aalms-release.jks` | Yes |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password | Yes |
| `ANDROID_KEY_ALIAS` | Key alias (e.g., `aalms_release`) | Yes |
| `ANDROID_KEY_PASSWORD` | Key password | Yes |
| `SUPABASE_URL` | Supabase project URL (defaults to `.env.example` if omitted) | Optional |
| `SUPABASE_KEY` | Supabase publishable/anon key | Optional |

### 3. Publish the First Release

Create and push a version tag:

```bash
git tag v1.0.0
git push origin v1.0.0
```

You can also trigger the workflow manually from **Actions → Android Release CI/CD → Run workflow** and enter a tag such as `v1.0.0`.

During the run:
- `versionName` is automatically set from the tag (e.g., `v1.0.0` → `"1.0.0"`).
- `versionCode` is automatically incremented for each release (`1 + github.run_number`).
- Unit tests (`:app:testDebugUnitTest`) must pass before the Release APK is built.

### 4. Download the Final APK

Once the workflow succeeds:
1. Open the repository on GitHub and click **Releases** in the right sidebar (or `/releases`).
2. Select the release matching your tag (e.g., `v1.0.0`).
3. Download **`AALMS-v1.0.0.apk`** and **`AALMS-v1.0.0.apk.sha256`**.
4. Optionally verify integrity locally:
   ```bash
   sha256sum -c AALMS-v1.0.0.apk.sha256
   ```

### 5. Publish Subsequent Versions

To ship the next update, commit your changes and push a new SemVer tag:

```bash
git tag v1.1.0
git push origin v1.1.0
```

GitHub Actions will automatically run tests, increment `versionCode`, set `versionName` to `"1.1.0"`, sign `AALMS-v1.1.0.apk` with the same release key, and create the `v1.1.0` GitHub Release with auto-generated release notes. Re-running the workflow on an existing tag updates that release and replaces its assets cleanly without creating duplicates.

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

---
Developed by [CodeNameAmir](https://github.com/CodeNameAmir)
