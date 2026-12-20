# Logbook (AALMS)

**Logbook (AALMS)** is an Android log management app built with **Kotlin** and **Jetpack Compose**, paired with an embedded **Ktor web dashboard** and an optional **Supabase PostgreSQL** backend accessed strictly through `SECURITY DEFINER` RPC functions and a Turnstile-protected Edge Function.

It supports both offline-first **Local SQLite (Room)** storage and **Supabase Cloud** mode using the same workspace model, with bidirectional sync between local and cloud workspaces.

---

## Overview & Key Features

### Native Android App
- **Material 3 Compose UI**: Edge-to-edge layouts, adaptive splash and launcher icon, dark-first styling with customizable accent themes, and bundled fonts (**Space Grotesk**, **Geist**, **Space Mono**, and **Vazirmatn**).
- **RTL-Safe Bilingual Support**: App chrome remains LTR so controls and chips do not mirror unexpectedly, log message text detects direction automatically (`TextDirection.Content`), and the sign-in screen supports `EN` / `FA`.
- **Dual Storage Modes & Sync**: Switch between **Local SQLite (Room)** and **Supabase Cloud (PostgreSQL)** with connectivity checks and recovery actions (`Retry` / `Switch to Local`).
- **Logs, Categories, Tags & Pinning**: Create, edit, pin, delete, search, and filter logs by category, `#tag`, pinned status, or attachments (file attachments are **Local SQLite mode only** and are not synced to Supabase).
- **Import / Export & Analytics**: JSON/CSV import and export (2 MB import cap, CSV formula-injection neutralization) plus summary statistics by category, tag, and day.
- **Public Auth Flows**:
  - **Local mode**: In-app username/password login and self-service registration (blocking reserved `admin` username).
  - **Cloud mode**: Email OTP sign-up and resend protected by **Cloudflare Turnstile**, email verification via `lb_verify_email`, login by username or email, forced password-change enforcement, and session-token rotation on password change.
- **Embedded Web Server Controls**: Toggle the local HTTP/SSE server from the in-app header pill or Android's **Quick Settings Tile** (`LogServerTileService`).

### Embedded Ktor Web Dashboard
- **Self-Hosted on Device**: Runs a Ktor CIO HTTP + SSE server (`LogServerService`) accessible over the local network at `http://<device-ip>:<port>`.
- **Live Updates & Full Workspace UI**: Responsive desktop table / mobile card layout, real-time Server-Sent Events (`/api/events`, `/api/logs/stream`), bulk actions (pin/unpin, category/tag update, copy JSON, export, delete), tabbed settings, analytics charts, and API token management.
- **Scoped API Tokens & Webhook Ingestion**: Issue revocable API tokens for `/api/webhook` and `/api/ingest` automation without exposing session cookies or account-management routes.
- **Mode Parity Notes**: Admin user management (`/api/admin/users`) and file attachments (`/uploads/{name}`, `/api/logs/{id}/attachments`) are available in **Local SQLite mode only**.

---

## Architecture Overview

```mermaid
flowchart LR
    subgraph Android["Android Device (com.cna.logbook)"]
        UI["Jetpack Compose UI\n(MVVM + StateFlow)"]
        Repo["LogRepository"]
        Room["Room SQLite\n(log_database v5)"]
        Prefs["DataStore (user_prefs)\n+ Android Keystore AES-GCM"]
        Web["Embedded Ktor Server\n(LogServerService + SSE)"]
        Turnstile["TurnstileWidget\n(WebView @ https://localhost/)"]
    end

    subgraph LAN["Local Network"]
        Browser["Browser Dashboard\n(HttpOnly WEB_SESSION Cookie)"]
        Webhook["Scripts / Webhooks\n(Bearer / X-API-Key)"]
    end

    subgraph Cloud["Self-Hosted Supabase Project"]
        PostgREST["PostgREST\n/rest/v1/rpc/lb_*"]
        Edge["Edge Function\n/functions/v1/public-auth\n(verify_jwt = false)"]
        DB["PostgreSQL\nRLS + Zero Direct Access\nSECURITY DEFINER RPCs"]
    end

    subgraph ThirdParty["External Services (Cloud Sign-Up)"]
        CF["Cloudflare Turnstile\nSiteverify API"]
        Email["Email Provider\n(Resend template)"]
    end

    UI --> Repo
    UI --> Turnstile
    Web --> Repo
    Browser <-->|"HTTP / SSE"| Web
    Webhook -->|"POST /api/webhook\nPOST /api/ingest"| Web
    Repo --> Room
    Repo --> Prefs
    Repo -->|"POST /rest/v1/rpc/lb_*"| PostgREST
    UI -->|"POST /functions/v1/public-auth\n(apikey only)"| Edge
    PostgREST --> DB
    Edge -->|"siteverify"| CF
    Edge -->|"send OTP"| Email
    Edge -->|"service_role RPCs"| DB
```

---

## Prerequisites

Exact versions read from the repository build configuration:

| Tool / SDK | Requirement | Source |
| --- | --- | --- |
| **Android Studio** | Current stable release supporting AGP `9.1.1` | `gradle/libs.versions.toml` |
| **JDK** | **JDK 21** (daemon toolchain; Java `11` bytecode target) | `gradle/gradle-daemon-jvm.properties`, `app/build.gradle.kts` |
| **Gradle** | Wrapper `9.3.1` (provided via `./gradlew`) | `gradle/wrapper/gradle-wrapper.properties` |
| **Kotlin / KSP** | Kotlin `2.4.0`, KSP `2.3.10` | `gradle/libs.versions.toml` |
| **Android SDK** | `compileSdk = 36`, `targetSdk = 36`, `minSdk = 24`, Build-Tools `36.0.0` | `app/build.gradle.kts`, `.github/workflows/release.yml` |
| **App Identifiers** | `applicationId = "com.cna.logbook"`, `namespace = "com.example.myapplication"` | `app/build.gradle.kts` |

### Optional External Accounts (Cloud Mode Only)
- **Supabase** project (free or self-hosted) for PostgreSQL storage, RPCs, and the `public-auth` Edge Function.
- **Cloudflare Turnstile** site key + secret key for public cloud sign-up and OTP resend verification.
- **Transactional Email Provider** (the included Edge Function template uses **Resend**) with a verified sender address to deliver 6-digit OTP verification codes.

> Local SQLite mode requires **zero** external accounts or API keys.

---

## Quick Start

### Option A: Local SQLite Mode (Offline-First)

1. **Clone the repository:**
   ```bash
   git clone https://github.com/YOUR_GITHUB_USER/YOUR_REPO.git
   cd YOUR_REPO
   ```
2. **Run unit tests or install the debug build:**
   ```bash
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:assembleDebug
   ```
   (Or open the project in Android Studio and run the `app` configuration.)
3. Because `.env.example` ships with placeholder values (`SUPABASE_KEY=your_supabase_anon_key`), the app starts cleanly with Cloud mode disabled (`SupabaseManager.isConfigured() == false`).
4. Sign up locally in the app (or use the embedded web dashboard after starting the server).

### Option B: Supabase Cloud Mode (Self-Hosted Backend)

1. **Initialize your Supabase backend** by following the complete walkthrough in [`docs/SELF_HOSTING.md`](docs/SELF_HOSTING.md):
   - Run [`supabase/schema.sql`](supabase/schema.sql) in the Supabase SQL Editor.
   - Optionally run [`supabase/create_admin_user.sql`](supabase/create_admin_user.sql) to create an initial verified account.
   - Configure server-only secrets and deploy [`supabase/functions/public-auth/index.ts`](supabase/functions/public-auth/index.ts) with `--no-verify-jwt` (configured in [`supabase/config.toml`](supabase/config.toml)).
2. **Create `.env` from `.env.example`:**
   ```bash
   cp .env.example .env
   ```
   Fill in your **public client-safe** values:
   ```dotenv
   SUPABASE_URL=https://YOUR_PROJECT_REF.supabase.co
   SUPABASE_KEY=YOUR_SUPABASE_PUBLISHABLE_OR_ANON_KEY
   TURNSTILE_SITE_KEY=YOUR_TURNSTILE_SITE_KEY
   ```
   > Never commit `.env`. The Secrets Gradle Plugin injects these keys into `BuildConfig` at build time.
   > In `SupabaseManager.kt`, `isConfigured()` treats any `SUPABASE_KEY` starting with `your_` (lowercase) as unconfigured.
3. **Build and run:**
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. Switch storage mode to **Supabase Cloud** inside the app (sign-in screen or Settings), sign up or sign in, and verify end-to-end sync.

---

## Configuration Reference

### 1. Android Client Configuration (`.env` / `BuildConfig`)

Injected by the Secrets Gradle Plugin (`propertiesFileName = ".env"`, `defaultPropertiesFileName = ".env.example"`).

| Key | Purpose | Required | Scope |
| --- | --- | --- | --- |
| `SUPABASE_URL` | Base HTTPS URL of your Supabase project (`https://YOUR_PROJECT_REF.supabase.co`) | Cloud mode | **Public (client-safe)** |
| `SUPABASE_KEY` | Supabase publishable / `anon` API key | Cloud mode | **Public (client-safe)** |
| `TURNSTILE_SITE_KEY` | Cloudflare Turnstile public site key used by `TurnstileWidget` (falls back to a default constant in `SupabaseManager.kt` if blank) | Optional (recommended for self-hosting) | **Public (client-safe)** |
| `TURNSTILE_BASE_URL` | Hardcoded `buildConfigField` (`"https://localhost/"`) in `app/build.gradle.kts` used as the WebView base URL for Turnstile | Built-in | **Public (client-safe)** |

### 2. Build & Release Signing Configuration

| Variable / Property | Purpose | Required | Scope |
| --- | --- | --- | --- |
| `keystore.properties` | Local signing properties file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); copy from `keystore.properties.example` (gitignored) | Local release builds | **Secret (local only)** |
| `RELEASE_STORE_FILE` | Path to `.jks`/`.keystore` file for release signing (overrides `keystore.properties`) | Release builds (CI / env) | **Secret (local / CI only)** |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded release keystore decoded to a temporary file by `.github/workflows/release.yml` | GitHub Releases | **Secret (CI only)** |
| `ANDROID_KEYSTORE_PASSWORD` | GitHub Actions secret for keystore password (workflow also falls back to `RELEASE_STORE_PASSWORD`) | GitHub Releases | **Secret (CI only)** |
| `ANDROID_KEY_ALIAS` | GitHub Actions secret for signing key alias (workflow also falls back to `RELEASE_KEY_ALIAS`) | GitHub Releases | **Secret (CI only)** |
| `ANDROID_KEY_PASSWORD` | GitHub Actions secret for signing key password (workflow also falls back to `RELEASE_KEY_PASSWORD`) | GitHub Releases | **Secret (CI only)** |
| `RELEASE_STORE_PASSWORD` | Keystore password env var read directly by Gradle (or fallback CI secret) | Release builds | **Secret (local / CI only)** |
| `RELEASE_KEY_ALIAS` | Signing key alias env var read directly by Gradle (or fallback CI secret) | Release builds | **Secret (local / CI only)** |
| `RELEASE_KEY_PASSWORD` | Signing key password env var read directly by Gradle (or fallback CI secret) | Release builds | **Secret (local / CI only)** |
| `-PenableAbiSplits=true` | Enables `arm64-v8a`, `armeabi-v7a`, and `universal` APK splits | Optional | Build property |
| `-PversionName` / `APP_VERSION_NAME` | Overrides default `versionName` (`"1.0"`) | Optional | Build property / env |
| `-PversionCode` / `APP_VERSION_CODE` | Overrides default `versionCode` (`1`) | Optional | Build property / env |

### 3. Supabase Edge Function Secrets (`public-auth`)

Set via `supabase secrets set ...` (or the Supabase Dashboard). **NEVER place any of these in `.env`, `BuildConfig`, GitHub Actions client env, or Android source code.**

| Secret Name | Purpose | Required | Scope |
| --- | --- | --- | --- |
| `SUPABASE_URL` | Project URL (typically auto-injected by Supabase) | Yes | **Server-only** |
| `SUPABASE_SERVICE_ROLE_KEY` | Privileged key used exclusively to call `lb_register_pending_user`, `lb_issue_email_otp`, and `lb_service_clear_otp_cooldown` RPCs | Yes | **Server-only (NEVER in Android)** |
| `TURNSTILE_SECRET_KEY` | Cloudflare Turnstile secret key for `siteverify` | Yes | **Server-only (NEVER in Android)** |
| `RESEND_API_KEY` | API key for transactional email delivery (Resend template) | Yes | **Server-only (NEVER in Android)** |
| `RESEND_FROM_EMAIL` | Verified sender identity (e.g. `Logbook <noreply@yourdomain.com>`) | Yes | **Server-only** |
| `TURNSTILE_ALLOWED_HOSTNAMES` | Comma-separated expected Turnstile hostnames (e.g. `localhost`) | Optional (recommended) | **Server-only** |
| `APP_NAME` | Display name in email subject/body (default: `Logbook`) | Optional | **Server-only** |
| `OTP_TTL_MINUTES` | Verification code lifetime in minutes (default: `10`, clamped `5..60`) | Optional | **Server-only** |
| `ALLOWED_ORIGINS` | Comma-separated browser CORS origins (omitted by default) | Optional | **Server-only** |

---

## Build & Test Commands

Run from the repository root:

```bash
# Run JVM / Robolectric unit tests
./gradlew :app:testDebugUnitTest

# Build Debug APK
./gradlew :app:assembleDebug

# Build signed Release APKs (ABI splits + universal)
./gradlew :app:assembleRelease \
  -PenableAbiSplits=true \
  -PversionName="1.0.0" \
  -PversionCode=2

# Build signed Android App Bundle (.aab)
./gradlew :app:bundleRelease \
  -PversionName="1.0.0" \
  -PversionCode=2
```

### Installation & Automatic Updates via Obtainium

Pre-built signed APKs are published on GitHub Releases and ready for automatic updates with **[Obtainium](https://github.com/ImranR98/Obtainium)**:

1. Open **Obtainium** on your Android device and tap **Add App**.
2. Enter this repository's GitHub Releases URL:
   ```text
   https://github.com/YOUR_GITHUB_USER/YOUR_REPO
   ```
   (Replace with your fork or upstream repository URL, or paste its `/releases` URL directly.)
3. Under **APK filter regular expression** (optional, recommended for smaller downloads):
   - Modern 64-bit devices: `arm64-v8a\.apk$`
   - Older 32-bit devices: `armeabi-v7a\.apk$`
   - Universal fallback: `universal\.apk$`
4. Tap **Add** and **Install**. Obtainium tracks new `v*` releases and verifies that update signatures match your installed release keystore (`com.cna.logbook`).

#### SHA-256 Verification

Every GitHub Release attaches `SHA256SUMS.txt` alongside the signed APKs and AAB. To verify a downloaded artifact locally:

```bash
sha256sum -c SHA256SUMS.txt --ignore-missing
```

Or on Windows PowerShell:

```powershell
Get-FileHash .\Logbook-v1.0.0-arm64-v8a.apk -Algorithm SHA256
```

Compare the output hash against the corresponding line in `SHA256SUMS.txt` (or the release notes table).

### Automated GitHub Releases

`.github/workflows/release.yml` runs on pushes to tags matching `v*` (or manual `workflow_dispatch` with a `tag` input):
1. Validates required signing secrets and fails fast if any are missing.
2. Runs `./gradlew :app:testDebugUnitTest --no-daemon`.
3. Decodes `ANDROID_KEYSTORE_BASE64` to a temporary `.jks` file and writes only public client configuration (`SUPABASE_URL`, `SUPABASE_ANON_KEY`, `TURNSTILE_SITE_KEY`) into a temporary `.env` file (both deleted in an `if: always()` cleanup step).
4. Builds R8-minified, signed Release APKs (`Logbook-<tag>-arm64-v8a.apk`, `Logbook-<tag>-armeabi-v7a.apk`, `Logbook-<tag>-universal.apk`) and `Logbook-<tag>.aab`.
5. Verifies signatures with `apksigner` / `jarsigner`, generates and checks `SHA256SUMS.txt`, and publishes all assets plus `SHA256SUMS.txt` to the GitHub Release.

#### Required GitHub Actions Secrets & Variables

Configure under **Repository Settings → Secrets and variables → Actions**:

| Name | Type | Purpose |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Secret (required) | Base64-encoded release `.jks`/`.keystore` (`base64 -w 0 release.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | Secret (required) | Keystore password (fallback: `RELEASE_STORE_PASSWORD`) |
| `ANDROID_KEY_ALIAS` | Secret (required) | Signing key alias (fallback: `RELEASE_KEY_ALIAS`) |
| `ANDROID_KEY_PASSWORD` | Secret (required) | Signing key password (fallback: `RELEASE_KEY_PASSWORD`) |
| `SUPABASE_URL` | Secret or Variable (optional) | Public Supabase project URL for Cloud mode |
| `SUPABASE_ANON_KEY` | Secret or Variable (optional) | Public Supabase `anon`/publishable key (workflow also falls back to legacy `SUPABASE_KEY` if set; mapped to `.env` `SUPABASE_KEY` for `BuildConfig`) |
| `TURNSTILE_SITE_KEY` | Secret or Variable (optional) | Public Cloudflare Turnstile site key |

> Never add `SUPABASE_SERVICE_ROLE_KEY`, `RESEND_API_KEY`, or `TURNSTILE_SECRET_KEY` to GitHub Actions Android build secrets or Gradle properties.

---

## Security Overview

Key safeguards verified directly in this codebase:

- **Encrypted Cloud Session Tokens**: `AndroidKeystoreTokenCipher` wraps Supabase session tokens with **256-bit AES-GCM** (`enc_v1:` prefix) backed by Android Keystore before storing them in DataStore (`user_prefs`), auto-migrating legacy plaintext values.
- **In-Memory Auto-Login Buffer**: `PendingAutoLoginBuffer` holds passwords solely in memory for one-shot post-OTP sign-in and clears them immediately on consume or `onCleared()`.
- **Locked-Down Database Architecture**: [`supabase/schema.sql`](supabase/schema.sql) enables RLS with zero open policies, revokes all direct table access from `PUBLIC`, `anon`, and `authenticated`, and exposes only parameterized `SECURITY DEFINER` RPCs with a fixed `search_path`. Every workspace RPC derives `user_id` strictly from a hashed session token (`lb_sessions`), never from client input.
- **Network & Backup Hardening**: `requireHttpsUrl` enforces HTTPS for Supabase traffic; strict JSON parsing (`isLenient = false`); `network_security_config.xml` disables cleartext globally except `localhost`/`127.0.0.1`; `android:allowBackup="false"` with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- **Embedded Web Server Protections** (`LogServerService` & `WebServerSecurity`):
  - Opaque 256-bit CSPRNG `WEB_SESSION` cookies (`HttpOnly`, `SameSite=Lax`, stored server-side in memory).
  - CSRF `Origin`/`Referer` validation against request `Host` and server port.
  - Per-IP in-memory rate limiting (login: `10/60s`, signup: `5/300s`).
  - API tokens hashed with SHA-256 and compared in constant time; explicitly blocked (`403`) on `/api/change-password`, `/api/admin/*`, `/api/tokens`, `/api/database-mode`, `/api/sync`, and `/api/export`.
  - Strict CSP headers on HTML pages, `X-Content-Type-Options: nosniff`, path-traversal confinement + 10 MB upload cap in `FileUtils`, and isolated coroutine session tokens so LAN web sessions never inherit the Android owner's cloud session.

---

## Project Structure

```text
.
├── app/
│   ├── build.gradle.kts                       # Android SDK, BuildConfig, ABI splits, signing
│   ├── proguard-rules.pro                     # R8 rules
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml            # Permissions, MainActivity, LogServerService, TileService
│       │   ├── assets/web/                    # Embedded Ktor web dashboard (HTML/CSS/JS)
│       │   ├── java/com/example/myapplication/
│       │   │   ├── data/
│       │   │   │   ├── local/                 # Room DB (log_database v5), DAOs, entities
│       │   │   │   ├── model/                 # Domain & DTO models
│       │   │   │   ├── repository/            # LogRepository (dual Local / Cloud routing)
│       │   │   │   └── supabase/              # SupabaseManager, AuthTransport, SupabaseLogService
│       │   │   ├── service/                   # LogServerService, WebServerSecurity, TileService
│       │   │   ├── ui/                        # Jetpack Compose screens, ViewModels, TurnstileWidget
│       │   │   └── util/                      # SecureTokenCipher, PasswordUtils, FileUtils, ImportExportUtils
│       │   └── res/xml/                       # network_security_config, backup & extraction rules
│       └── test/                              # JVM unit tests (security, contracts, RPC service)
├── docs/
│   └── SELF_HOSTING.md                        # Complete step-by-step backend self-hosting guide
├── supabase/
│   ├── schema.sql                             # Complete runnable PostgreSQL/Supabase setup (recommended)
│   ├── create_admin_user.sql                  # Optional script to seed an initial verified account
│   ├── config.toml                            # Edge Function config (`verify_jwt = false` for public-auth)
│   └── functions/public-auth/index.ts         # Deno/TypeScript Edge Function template
├── .github/workflows/release.yml              # Signed APK/AAB release CI/CD
├── .env.example                               # Sanitized client config template
├── PRIVACY_POLICY.md                          # App privacy policy
└── LICENSE                                    # License file
```

---

## Documentation Links

- [Self-Hosting Guide (`docs/SELF_HOSTING.md`)](docs/SELF_HOSTING.md)
- [Supabase Schema & RPCs (`supabase/schema.sql`)](supabase/schema.sql)
- [Create Initial Verified User (`supabase/create_admin_user.sql`)](supabase/create_admin_user.sql)
- [Edge Function Template (`supabase/functions/public-auth/index.ts`)](supabase/functions/public-auth/index.ts)
- [Privacy Policy (`PRIVACY_POLICY.md`)](PRIVACY_POLICY.md)
- [License (`LICENSE`)](LICENSE)
