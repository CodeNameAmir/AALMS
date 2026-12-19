# Self-Hosting Guide

This guide walks through setting up your own **Supabase** backend, **Cloudflare Turnstile** challenge, transactional email sender, and **Logbook (AALMS)** Android client from scratch.

All commands and templates below use placeholder values—replace them with your own project settings and never commit real credentials.

---

## 1. Create a Fresh Supabase Project & Initialize the Database

1. Create a new project in the [Supabase Dashboard](https://supabase.com/dashboard).
2. Save your **Project URL** (`https://YOUR_PROJECT_REF.supabase.co`) and **Publishable / `anon` key** (`Project Settings → API`).
   - Keep the `service_role` key strictly on the server side (Edge Function secrets only).
3. Open **SQL Editor → New Query**.
4. Copy the entire contents of [`supabase/schema.sql`](../supabase/schema.sql), paste it into the editor, and click **Run**.
   - The script is **idempotent** (safe to re-run).
   - It enables `pgcrypto`, creates 9 tables (`users`, `lb_sessions`, `lb_email_otps`, `categories`, `tags`, `logs`, `log_tags`, `lb_api_tokens`, `lb_rate_limits`), enables RLS with zero open policies, revokes direct table privileges from `PUBLIC`, `anon`, and `authenticated`, installs 21 client-callable `lb_*` RPCs plus 3 `service_role`-only `lb_service_*` RPCs, and reloads the PostgREST schema cache (`NOTIFY pgrst, 'reload schema';`).
5. *(Optional)* Create an initial verified account without going through email OTP:
   - Open [`supabase/create_admin_user.sql`](../supabase/create_admin_user.sql).
   - Replace the placeholder username, email, and strong password.
   - Run it in the Supabase SQL Editor. It creates a verified user and seeds starter categories (`General`, `System`, `API`).

> **Important:** Do **not** run `supabase/secure_rpc_setup.sql` or `supabase/enable_public_registration.sql` for a fresh setup. Those are legacy scripts for older client versions (`app_*` RPCs and `lb_register`). The current Android client calls only `lb_*` RPCs from `supabase/schema.sql` and the `public-auth` Edge Function.

---

## 2. Configure Secrets & Deploy the `public-auth` Edge Function

The Android client invokes `POST https://YOUR_PROJECT_REF.supabase.co/functions/v1/public-auth` with only the `apikey` header (no user `Authorization: Bearer` JWT) during public sign-up and OTP resend. Therefore, **`verify_jwt = false` (`--no-verify-jwt`) is mandatory**.

### Install & Link Supabase CLI

```bash
npm install -g supabase
supabase login
supabase link --project-ref YOUR_PROJECT_REF
```

### Set Edge Function Secrets (Server-Only)

```bash
supabase secrets set \
  TURNSTILE_SECRET_KEY="YOUR_TURNSTILE_SECRET_KEY" \
  RESEND_API_KEY="YOUR_RESEND_API_KEY" \
  RESEND_FROM_EMAIL="Logbook <noreply@yourdomain.com>" \
  TURNSTILE_ALLOWED_HOSTNAMES="localhost" \
  APP_NAME="Logbook" \
  OTP_TTL_MINUTES="15" \
  OTP_COOLDOWN_SECONDS="60"
```

- `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` are injected automatically by Supabase into deployed Edge Functions (only specify them manually in local `supabase functions serve` testing).
- `ALLOWED_ORIGINS` is optional and only needed if you later call `public-auth` from a browser domain (comma-separated origins, no wildcard `*`).

### Deploy with JWT Verification Disabled

Verify that [`supabase/config.toml`](../supabase/config.toml) contains:

```toml
[functions.public-auth]
verify_jwt = false
```

Then deploy:

```bash
supabase functions deploy public-auth --no-verify-jwt
```

---

## 3. Configure Third-Party Services

### Cloudflare Turnstile (CAPTCHA)
1. In the Cloudflare Dashboard, open **Turnstile → Add Site**.
2. Add **`localhost`** to the **Allowed Hostnames** list.
   - **Why `localhost`?** In `app/build.gradle.kts`, `TURNSTILE_BASE_URL` is hardcoded to `"https://localhost/"`, which `TurnstileWidget.kt` uses as the WebView origin when loading the Turnstile widget.
3. Choose **Managed** or **Non-Interactive** mode (or a testing key pair during local development).
4. Copy the **Site Key** into your Android `.env` file (`TURNSTILE_SITE_KEY`).
5. Copy the **Secret Key** into Supabase Edge Function secrets (`TURNSTILE_SECRET_KEY`).

### Transactional Email Provider (OTP Delivery)
- The included template in [`supabase/functions/public-auth/index.ts`](../supabase/functions/public-auth/index.ts) uses **Resend** (`https://api.resend.com/emails`) via pure `fetch` with zero npm dependencies.
- Verify your sending domain in Resend (SPF/DKIM DNS records) and set `RESEND_FROM_EMAIL="Logbook <noreply@yourdomain.com>"`.
- To use another provider (Postmark, Mailgun, SendGrid, SES, or self-hosted SMTP relay), replace only the `sendVerificationEmail()` function inside `index.ts`. The Android client never communicates with the email provider directly.

---

## 4. Connect the Android App & Verify End-to-End

1. Copy `.env.example` to `.env` in the repository root:
   ```bash
   cp .env.example .env
   ```
2. Edit `.env` with your **public** client-safe values:
   ```dotenv
   SUPABASE_URL=https://YOUR_PROJECT_REF.supabase.co
   SUPABASE_KEY=YOUR_SUPABASE_PUBLISHABLE_OR_ANON_KEY
   TURNSTILE_SITE_KEY=YOUR_TURNSTILE_SITE_KEY
   ```
   > Note: `SupabaseManager.kt` contains a fallback `DEFAULT_TURNSTILE_SITE_KEY` constant that is used only when `TURNSTILE_SITE_KEY` is blank. Always set your own `TURNSTILE_SITE_KEY` in `.env` (and in GitHub Actions secrets if using CI releases) so it matches your `TURNSTILE_SECRET_KEY`.
3. Build and install the app:
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. **End-to-End Smoke Test Checklist:**
   - **Direct table lockout check:** Query `GET https://YOUR_PROJECT_REF.supabase.co/rest/v1/logs` with only your `anon` key → must fail (`401`/`403` permission denied), confirming direct table access is revoked.
   - **Edge Function check (optional cURL):**
     ```bash
     curl -i -X POST "https://YOUR_PROJECT_REF.supabase.co/functions/v1/public-auth" \
       -H "apikey: YOUR_SUPABASE_ANON_KEY" \
       -H "Content-Type: application/json" \
       -d '{"action":"resend_otp","email":"test@example.com","turnstile_token":"invalid"}'
     ```
     Expect HTTP `400` with `{"ok":false,"code":"CAPTCHA_FAILED",...}` (NOT `401 Missing authorization header`).
   - **Sign-Up + OTP + Auto-Login:** Switch the app to **Supabase Cloud**, sign up with a real email, complete the Turnstile widget, enter the 6-digit email OTP, and confirm the app logs in and opens the workspace.
   - **Workspace CRUD:** Create a category, create a log with `#tags`, pin/unpin it, edit it, and pull to refresh or re-login to confirm persistence.
   - **API Tokens:** Open Tools / Settings → API Tokens, create a token, verify the raw token is shown once, and delete it.
   - **Embedded Ktor Server:** Start the server from the app header or Quick Settings Tile, open `http://<device-ip>:<port>` on the same Wi-Fi network, sign in, and confirm changes sync live.

### Using GitHub Actions Releases

Add these repository secrets under **Settings → Secrets and variables → Actions**:
- Signing: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`
- Cloud config (client-safe): `SUPABASE_URL`, `SUPABASE_KEY`, `TURNSTILE_SITE_KEY`

---

## 5. Client ↔ Backend API Contract Reference

### Edge Function: `POST /functions/v1/public-auth`

Client headers: `apikey: <SUPABASE_KEY>`, `Content-Type: application/json` (no `Authorization: Bearer`).

- **`action: "signup"`**
  - Request: `{ "action": "signup", "username", "email", "password", "turnstile_token" }`
  - `201`: `{ "ok": true, "verification_pending": true, "email", "username", "message" }`
  - `400`: `CAPTCHA_FAILED` | `INVALID_EMAIL` | `INVALID_USERNAME` | `INVALID_PASSWORD`
  - `409`: `EMAIL_TAKEN` | `USERNAME_TAKEN` | `EMAIL_PENDING_VERIFICATION` (with `verification_pending: true`)
  - `429`: `RATE_LIMITED` | `OTP_COOLDOWN`
  - `502`: `EMAIL_DELIVERY_FAILED` (with `verification_pending: true`)
- **`action: "resend_otp"`**
  - Request: `{ "action": "resend_otp", "email", "turnstile_token" }`
  - `200`: `{ "ok": true, "message" }` (non-enumerating when account is missing or already verified)
  - `400`: `CAPTCHA_FAILED` | `INVALID_EMAIL`
  - `429`: `OTP_COOLDOWN` | `RATE_LIMITED`
  - `502`: `EMAIL_DELIVERY_FAILED`

### Client-Callable PostgreSQL RPCs (`POST /rest/v1/rpc/<name>`)

All 21 functions implemented in [`supabase/schema.sql`](../supabase/schema.sql) and callable by `anon`/`authenticated`:

- **Auth & Session:** `lb_login`, `lb_verify_email`, `lb_me`, `lb_logout`, `lb_change_password`
- **Workspace:** `lb_get_workspace`
- **Categories:** `lb_create_category`, `lb_update_category`, `lb_delete_category`
- **Tags:** `lb_create_or_get_tag`, `lb_update_tag`, `lb_delete_tag`
- **Logs:** `lb_create_log`, `lb_update_log`, `lb_delete_log`, `lb_toggle_pin`
- **Import / Export:** `lb_import_logs`, `lb_export_logs`
- **API Tokens:** `lb_list_api_tokens`, `lb_create_api_token`, `lb_delete_api_token`

### Internal `service_role`-Only RPCs

Revoked from `PUBLIC`, `anon`, and `authenticated`; called exclusively by `public-auth`:

- `lb_service_create_pending_user`
- `lb_service_issue_email_otp`
- `lb_service_clear_otp_cooldown`

---

## 6. Troubleshooting

| Symptom / Error Code | Likely Cause | Fix |
| --- | --- | --- |
| `401` / `"Missing authorization header"` from `public-auth` | Edge Function deployed with JWT verification enabled | Verify `verify_jwt = false` in `supabase/config.toml` and redeploy with `supabase functions deploy public-auth --no-verify-jwt`. |
| `CAPTCHA_FAILED` | Site key / secret key mismatch, or `localhost` missing from Turnstile hostnames | Confirm `TURNSTILE_SITE_KEY` in `.env` pairs with `TURNSTILE_SECRET_KEY` in Supabase secrets, and add `localhost` to Turnstile Allowed Hostnames. |
| `EMAIL_DELIVERY_FAILED` (`502`) | Invalid `RESEND_API_KEY` or unverified `RESEND_FROM_EMAIL` domain | Check Edge Function logs (`supabase functions logs public-auth`), verify sender DNS in Resend, and retry (cooldown is automatically cleared on failure). |
| `EMAIL_NOT_VERIFIED` on login | Account exists but email OTP has not been confirmed yet | Use the verification screen in the app to enter the 6-digit code or resend a new one. |
| `PGRST202` (function not found) | `supabase/schema.sql` not run or PostgREST schema cache stale | Re-run `supabase/schema.sql` in SQL Editor (includes `NOTIFY pgrst, 'reload schema';`). |
| `42501` / `UNAUTHORIZED: Session expired` | Session expired (7-day default), rotated on password change, or wiped | Sign in again. Verify `lb_login` returns a fresh token. |
| `PASSWORD_CHANGE_REQUIRED` | User row has `must_change_password = true` | Complete password change via `lb_change_password` before calling workspace RPCs. |
| `OTP_COOLDOWN` / `OTP_LOCKED` / `RATE_LIMITED` | Too many resend/verification/login attempts | Wait for cooldown or rate-limit window, or request a fresh OTP after cooldown ends. |
| App stays in Local SQLite mode | `SUPABASE_KEY` missing or still starts with `your_` | Set your real publishable/anon key in `.env` and rebuild (`./gradlew :app:assembleDebug`). |
| Embedded web server `403` on POST/PUT/DELETE | Cross-origin request or API token used on session-only route | Access via the exact `http://<device-ip>:<port>` origin shown in the app, and avoid using API tokens on `/api/change-password`, `/api/admin/*`, `/api/tokens`, `/api/database-mode`, `/api/sync`, or `/api/export`. |
| Cleartext HTTP blocked in Android client | Non-HTTPS `SUPABASE_URL` | `SupabaseManager` / `SupabaseLogService` and `network_security_config.xml` require `https://` for Supabase; cleartext is allowed only for `localhost` / `127.0.0.1`. |
