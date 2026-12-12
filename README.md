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

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

---
Developed by [CodeNameAmir](https://github.com/CodeNameAmir)
