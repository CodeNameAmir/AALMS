# Privacy Policy for Logbook

**Effective Date:** December 17, 2026  
**Developer Contact:** codenameamir.ai@gmail.com  
**Repository:** https://github.com/CodeNameAmir/AALMS

Logbook ("we", "our", or "the app") is a personal log and note management application for Android. This Privacy Policy explains what information the app handles, how it is stored, and your choices regarding your data.

---

## 1. Information the App Handles

Depending on the storage mode you choose, Logbook handles only the information you actively enter or create inside the app:

- **Account Information:** Username and password (stored exclusively as a salted BCrypt cryptographic hash—plaintext passwords are never stored).
- **Workspace Content:** Log messages, categories, tags, pin status, timestamps, and optional file attachments (when attached in Local SQLite mode).
- **API & Session Data:** Session tokens required to keep you signed in and optional API/webhook tokens you generate for the embedded web server or Supabase RPC integration.
- **App Preferences:** Selected theme/accent color, language preference, and embedded web server port stored locally via Android DataStore.

Logbook does **not** collect device contacts, precise location, call logs, SMS messages, camera/microphone recordings, or advertising identifiers.

---

## 2. Storage Modes & Where Data Lives

Logbook supports two independent storage modes that you can choose on the Sign-In screen or inside Settings:

1. **Local SQLite Mode (On-Device Only):**
   - All accounts, logs, categories, tags, and file attachments are stored strictly on your device inside the app's private SQLite (Room) database and private app storage.
   - No workspace data is sent to external servers in Local Mode.

2. **Cloud Mode (Supabase PostgreSQL):**
   - When you choose to sign up or sign in with **Supabase Postgres**, your account credentials, session token, logs, categories, tags, and API tokens are transmitted over encrypted HTTPS to the configured Supabase backend (`supabase.co`) so your workspace can sync across devices and the web dashboard.

---

## 3. Embedded Local Web Dashboard (LAN)

Logbook includes an optional embedded web server (`Logbook Server`) that you can manually start or stop from the app or Quick Settings Tile. When running:

- It serves the Logbook web dashboard on your local Wi-Fi network (`http://<device-ip>:<port>`).
- Access requires signing in with your username and password or a valid API token you created.
- It only runs when you start it and shows an ongoing notification while active.

---

## 4. Third-Party Services, Ads & Tracking

- **No Advertising:** Logbook contains zero advertisements and zero ad SDKs.
- **No Behavioral Analytics or Tracking:** Logbook does not use third-party analytics, crash-tracking trackers, or cross-app tracking.
- **Cloud Infrastructure (Cloud Mode Only):** Supabase acts solely as the database/RPC hosting provider when you choose Cloud Mode. We do not sell, rent, or trade your data with third parties.

---

## 5. Data Security

- Passwords are hashed using BCrypt before storage.
- Cloud requests communicate exclusively over HTTPS via parameterized `SECURITY DEFINER` RPC functions without open direct table access.
- Local preferences and session tokens are stored inside Android's private app sandbox.

---

## 6. Data Retention, Export & Deletion

- **In-App Data Control:** You can export your logs (JSON or CSV) and delete individual logs, categories, tags, attachments, or API tokens at any time.
- **In-App Account Deletion (Local & Cloud):** Open **Tools / Settings → Account & Security → Delete Account**, enter your current password to confirm, and your account along with all associated logs, categories, tags, sessions, attachments (local), and API tokens will be permanently deleted.
- **Local Data:** Uninstalling the app or clearing app storage from Android Settings also permanently deletes all local SQLite data and preferences.
- **External Cloud Account Deletion Request:** If you no longer have the app installed, you can follow the instructions on our Account Deletion web page (`docs/delete-account.html`) or email **codenameamir.ai@gmail.com** with your username from the email associated with your account.

---

## 7. Children's Privacy

Logbook is a general productivity utility and is not directed at children under the age of 13. We do not knowingly collect personal information from children.

---

## 8. Changes & Contact

We may update this Privacy Policy from time to time; any updates will be published at this page with a revised effective date.

If you have any questions or privacy requests, please contact:  
**Email:** codenameamir.ai@gmail.com
