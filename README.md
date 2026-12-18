# Logbook (AALMS)

A full-featured **Android** log management application and embedded **Ktor Web Dashboard** designed to share the same backend and data model as the **Logbook Personal CMS** (`Supabase PostgreSQL` via `SECURITY DEFINER` RPCs) while also supporting fast, offline-first **Local SQLite** storage.

## 🚀 Features

### Native Android App
- **Modern Material 3 UI**: Built with **Jetpack Compose**, dark-mode adaptive splash & launcher icon, edge-to-edge layouts, and custom typography (**Space Grotesk**, **Geist**, **Space Mono**, and **Vazirmatn**).
- **Theme & Accent Personalization**: Choose customizable accent themes while keeping the chrome quiet—accent hues highlight primary controls, the `General` category dot, links, and attachment badges.
- **RTL-Safe Bilingual Experience**: English app chrome stays strictly LTR so tags, buttons, and filters never mirror awkwardly on Persian-locale devices, while log messages automatically detect text direction (`TextDirection.Content`) and the Sign-In screen supports `EN` / `FA`.
- **Dual Storage Engine & Bidirectional Sync**: Switch seamlessly between **Local SQLite (Room)** for offline use and **Supabase Cloud (PostgreSQL)** backed by the shared CMS RPC layer, with live connectivity checks and clear **Retry** / **Switch to Local** recovery.
- **Quick Log Composer & Empty State CTA**: Floating bottom-right `+ New Log` FAB plus a centered onboarding button when no logs exist yet, opening an in-page composer overlay for messages, categories, multi-select `#tags`, pinning, and file attachments.
- **Tagging, Categories & Interactive Content**: Organize logs with custom-colored **Categories**, many-to-many **#Tags**, **Pinning**, clickable URLs, and attachment downloads.
- **Search, Filtering & Skeleton Shimmers**: Real-time search across messages/categories/tags, horizontally scrollable filter chips (`Pinned`, `Has Attachment`, `All categories`, `All tags`) with non-overlapping scroll arrows, and shimmer skeleton placeholders during initial loads.
- **Quick Settings Tile & Live Server Pill**: Start or stop the embedded Ktor web server directly from the header pill (`http://<ip>:<port>`) or Android's **Quick Settings Tile**, and manage tools, statistics, API tokens, and JSON/CSV import & export inside **Tools**.
- **Open Local & Cloud Registration**: Self-service Sign Up works in both Local SQLite and Supabase Cloud modes (via the `lb_register` RPC), with forced password change support when needed.

### Embedded Web Server (`Logbook` Dashboard)
- **Built-in Ktor Server**: Toggle an HTTP + SSE server from the Android app or Quick Settings Tile (`http://<device-ip>:<port>`) with live background sync across browser tabs (`visibilitychange` / `focus`) without disruptive loading flashes.
- **Responsive Workspace & Skeleton Parity**: Desktop fixed-layout table (`table-layout: fixed`) that avoids clipping columns on narrower screens, automatic mobile card view (`<= 840px`), single-line `50.67px` shimmer skeletons matching real rows, and a centered `+ Add Log` prompt when empty.
- **Compact Bulk Selection Bar**: Select multiple logs to reveal a streamlined action bar featuring a smart context-aware **Pin / Unpin** toggle, quick-pick **Category** & **Tag** popovers, **Copy JSON**, merged **Export (JSON / CSV)** menu, and **Delete**—each with distinct action-specific feedback animations.
- **Action Menu & Detail View**: Every log row and card includes a toggleable `⋮` menu (`Edit`, `Pin / Unpin`, `Copy`, `Delete`) with crisp icons, plus a modal detail view with clickable attachment download links.
- **Multilingual / RTL Text Support**: Automatic `dir="auto"` (`unicode-bidi: plaintext`) and Persian-friendly monospace/sans typography across table cells, mobile cards, and import previews.
- **Tabbed Workspace Settings**: Unified settings modal matching **General** (account, theme swatches: Graphite, Midnight, Forest, Royal, Warm, Light, password update, storage switcher, page size), **Categories & Tags**, **Import & Export** (showing structured import stats, chips, and record previews), and **API & Webhooks** (token management & cURL examples).
- **Analytics**: Interactive **Chart.js** dashboard for category distribution, top tags, and daily log activity.

## 🔐 Backend & Security Architecture (Supabase CMS RPCs)

Direct client-side `.from("...")` table access is intentionally **not used**. All cloud authentication and CRUD operations communicate through the production CMS `SECURITY DEFINER` PostgreSQL RPC functions using session tokens stored locally in **DataStore**:
- **Auth & Sessions**: `lb_register`, `lb_login`, `lb_me`, `lb_logout`, `lb_change_password` *(run `supabase/enable_public_registration.sql` in Supabase SQL Editor to enable `lb_register` if upgrading an existing database)*
- **Workspace & Data**: `lb_get_workspace`, `lb_create_log`, `lb_update_log`, `lb_delete_log`, `lb_toggle_pin`
- **Categories & Tags**: `lb_create_category`, `lb_update_category`, `lb_delete_category`, `lb_create_or_get_tag`, `lb_update_tag`, `lb_delete_tag`
- **Import / Export & Tokens**: `lb_import_logs`, `lb_export_logs`, `lb_list_api_tokens`, `lb_create_api_token`, `lb_delete_api_token`

## 🛠 Tech Stack

- **Language**: Kotlin (JDK 21 / Java 11 bytecode target, Android SDK 24–35)
- **UI**: Jetpack Compose (Material Design 3) + Material Icons Extended + Navigation Compose
- **Local Persistence**: Room (with KSP) & DataStore Preferences
- **Cloud Backend**: Supabase Kotlin SDK (`supabase-kt` Postgrest) + Ktor CIO Client
- **Embedded Web Server**: Ktor Server (`CIO`, `Sessions`, `SSE`, `ContentNegotiation`) + Android `TileService`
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
   - Sign in on the Android app and tap the **Play** button in the top bar (or use the **Logbook Server** Quick Settings Tile) to start the embedded server.
   - Open the displayed URL (e.g., `http://192.168.1.10:8080`) in a browser on the same network.

## 📦 Automated Releases (CI/CD with GitHub Actions)

This repository includes a GitHub Actions workflow (`.github/workflows/release.yml`) that runs unit tests, builds R8-minified & signed Release APKs (`arm64-v8a`, `armeabi-v7a` + `universal`) and an Android App Bundle (`.aab`), verifies signatures and SHA-256 checksums, and publishes a GitHub Release automatically whenever a version tag (`v*`, such as `v1.2.5`) is pushed.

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
| `SUPABASE_KEY` | Supabase publishable/anon key (required for Supabase Cloud; AI Studio Secrets are not pushed to GitHub) | Required for Cloud |
| `TURNSTILE_SITE_KEY` | Cloudflare Turnstile public site key (defaults to `.env.example` if omitted) | Optional |

### 3. Publish a Release

Create and push a version tag:

```bash
git tag v1.2.5
git push origin v1.2.5
```

You can also trigger the workflow manually from **Actions → Android Release CI/CD → Run workflow** and enter a tag such as `v1.2.5`.

During the run:
- `versionName` is automatically set from the tag (e.g., `v1.2.5` → `"1.2.5"`).
- `versionCode` is automatically incremented for each release (`1 + github.run_number`).
- Unit tests (`:app:testDebugUnitTest`) must pass before the Release APKs and AAB are built with R8 minification and resource shrinking enabled.

### 4. Download & Verify

Once the workflow succeeds:
1. Open the repository on GitHub and click **Releases** in the right sidebar (or `/releases`).
2. Select the release matching your tag (e.g., `v1.2.5`).
3. Download the asset suited for your device:
   - **`Logbook-v1.2.5-arm64-v8a.apk`** *(Recommended)* — Smaller download optimized for modern 64-bit Android phones.
   - **`Logbook-v1.2.5-armeabi-v7a.apk`** — Optimized for older 32-bit Android phones.
   - **`Logbook-v1.2.5-universal.apk`** — Universal APK supporting all ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`).
   - **`Logbook-v1.2.5.aab`** — Signed Android App Bundle for Google Play or `bundletool`.
4. Optionally verify integrity locally by comparing `sha256sum` output against the SHA-256 hash listed in the Release Notes:
   ```bash
   sha256sum Logbook-v1.2.5-arm64-v8a.apk
   ```
5. **Installing from GitHub (Play Protect notice):** Because APKs downloaded directly from GitHub Releases are not distributed through Google Play, Android's Play Protect may show *"Play Protect hasn't seen an app from this developer before"*. Tap **More details → Install anyway** to proceed (always verify the SHA-256 hash above if unsure).

## 🔒 Privacy Policy

Read our [Privacy Policy](PRIVACY_POLICY.md) (also accessible in-app on the Sign-In screen, Server & Tools, and the embedded web dashboard).

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

---
Developed by [CodeNameAmir](https://github.com/CodeNameAmir)
