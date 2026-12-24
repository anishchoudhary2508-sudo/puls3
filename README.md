# Puls3

A self-hosted Android Device Owner MDM and live telemetry control deck powered by **Kotlin + Jetpack Compose**, **Supabase**, and **Next.js (Vercel)**.

- **`Puls3Agent`** (root directory): Native Android Device Owner agent (`minSdk 26`, `targetSdk 35`) providing foreground app tracking, daily screen-time sync, sensitive permission auditing, native app suspension (`setPackagesSuspended`), anti-uninstall protection (`setUninstallBlocked`), `DISALLOW_SAFE_BOOT`, remote screen lock (`lockNow`), 100% daily app quota auto-blocking with midnight auto-reset, and silent OTA self-updates via `PackageInstaller`.
- **`puls3-ctrl/`**: Authenticated Next.js App Router dashboard (`PULS3 // CTRL`) with Supabase Auth login gating, live Realtime telemetry, 7-day screen-time breakdowns, Focus Mode toggles, app/permission auditing, remote lock, and an `/admin` management panel.

## Architecture

```mermaid
flowchart LR
    Phone["Android Phone (Puls3Agent)<br/>Device Owner MDM + KeepAliveService"]
    Supa["Supabase<br/>Postgres + RLS + Auth + Realtime"]
    Web["puls3-ctrl (Next.js / Vercel)<br/>Dashboard + /admin + AuthGate"]

    Phone -- "PostgREST + apikey + x-puls3-secret<br/>device_status, installed_apps, daily_usage" --> Supa
    Supa -- "Realtime WS + 5s/30s Poll<br/>is_blocked, app_limits, remote_commands" --> Phone
    Web -- "Supabase Auth (Email/Password)<br/>RLS-protected queries & commands" --> Supa
    Phone -. "Optional OTA version.json + APK" .-> Web
```

### Key Security Model
- **Android (`Puls3Agent`)**: Reads all credentials (`SUPABASE_URL`, `SUPABASE_ANON_KEY`, optional `PULS3_SECRET_VALUE`, optional `DEVICE_OWNER_RELEASE_PIN`, optional `UPDATE_VERSION_URL`, and release keystore config) from gitignored `local.properties` via `BuildConfig` and Gradle `signingConfigs`.
- **Supabase RLS**: Dashboard access is gated by Supabase Auth (Email + Password; no public sign-up). Agent PostgREST requests attach `apikey` and an optional custom `x-puls3-secret` header so Row-Level Security policies can distinguish authenticated operator sessions from agent traffic.
  > **Note:** Any value compiled into an Android APK (`SUPABASE_ANON_KEY`, `PULS3_SECRET_VALUE`) can be extracted by reverse-engineering the binary. Treat `x-puls3-secret` as a lightweight request filter rather than a high-assurance secret on untrusted devices, and scope RLS policies strictly to the minimum required operations.
- **No Accessibility Service**: App blocking, anti-uninstall protection, Safe Boot blocking (`DISALLOW_SAFE_BOOT`), and remote screen locking run natively via `DevicePolicyManager` (without `DISALLOW_FACTORY_RESET`).

## Supabase Database Schema

Create these tables in your Supabase project:

| Table | Key Columns |
| --- | --- |
| `device_status` | `device_id` (PK), `device_name`, `is_screen_on`, `active_package`, `active_app_label`, `battery_level`, `is_charging`, `rustdesk_id`, `last_seen` |
| `installed_apps` | `device_id`, `package_name` (unique together), `app_name`, `install_date`, `granted_permissions` (`jsonb`), `is_blocked`, `updated_at` |
| `daily_usage` | `device_id`, `usage_date` (`YYYY-MM-DD`), `package_name` (unique together), `app_name`, `usage_ms`, `last_time_used`, `updated_at` |
| `app_limits` | `device_id`, `package_name`, `daily_limit_minutes`, `override_date` (`YYYY-MM-DD`, nullable) |
| `remote_commands` | `id` (uuid PK), `device_id`, `command` (`LOCK_SCREEN` \| `SYNC_NOW` \| `UNBLOCK:<pkg>`), `status` (`PENDING` \| `DONE` \| `EXPIRED` \| `FAILED`), `created_at` |

Enable **Supabase Realtime** (`postgres_changes`) for `device_status`, `installed_apps`, `daily_usage`, and `remote_commands`, and configure **Email/Password Auth** with your operator account.

## Setup

### 1. Android Agent (`Puls3Agent`)

1. Copy the template config:
   ```bash
   cp local.properties.example local.properties
   ```
2. Fill in `local.properties`:
   - `sdk.dir` — path to your Android SDK
   - `SUPABASE_URL` & `SUPABASE_ANON_KEY` — from Supabase **Project Settings → API**
   - `PULS3_SECRET_VALUE` — optional shared value sent as `x-puls3-secret` on PostgREST requests (leave blank if unused)
   - `DEVICE_OWNER_RELEASE_PIN` — optional 4–8 digit PIN to seed the in-app MDM Secret Key on first launch (leave blank to set it inside the app)
   - `UPDATE_VERSION_URL` — optional URL pointing to your hosted `version.json` for silent OTA self-updates
   - `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` — required only for signed release builds (`./gradlew assembleRelease`)
3. Build the app:
   ```bash
   ./gradlew assembleDebug
   # or, once keystore properties are set:
   ./gradlew assembleRelease
   ```
4. Provision as Device Owner (on a freshly reset device with no Google accounts added):
   - **ADB method:**
     ```bash
     adb install -r app/build/outputs/apk/release/app-release.apk
     adb shell dpm set-device-owner com.puls3.agent/.Puls3DeviceAdminReceiver
     ```
   - **Android Enterprise QR method:** The agent includes `GetProvisioningModeActivity` and `AdminPolicyComplianceActivity` (`PROVISIONING_MODE_FULLY_MANAGED_DEVICE`). Point your QR payload at your hosted signed release APK and SHA-256 package checksum.
5. Open **Puls3Agent** on the phone to grant **Usage Access** and **Ignore Battery Optimizations**, set your Device Name / optional RustDesk ID, and verify your Secret Key.

### 2. Web Dashboard (`puls3-ctrl`)

1. Install dependencies and copy env vars:
   ```bash
   cd puls3-ctrl
   npm install
   cp .env.example .env.local
   ```
2. Fill in `puls3-ctrl/.env.local`:
   - `NEXT_PUBLIC_SUPABASE_URL`
   - `NEXT_PUBLIC_SUPABASE_ANON_KEY`
   - `NEXT_PUBLIC_DEFAULT_DEVICE_ID` *(optional; falls back to the most recently seen device)*
3. Run locally or deploy to Vercel (configure the same environment variables in Vercel Project Settings):
   ```bash
   npm run dev
   # production build check
   npm run build
   ```
4. *(Optional OTA Hosting)* Copy your signed release APK to `puls3-ctrl/public/puls3-agent.apk` and update `puls3-ctrl/public/version.json` with `{ versionCode, versionName, changelog, apkUrl }`. Built `*.apk` files are gitignored so binaries containing your `BuildConfig` credentials are not committed.

## Open-Source Checklist

Never commit:
- `local.properties`
- `keystore.properties`, `*.jks`, `*.keystore`
- `puls3-ctrl/.env.local` (or any `.env*.local`)
- `*.apk` binaries (especially `puls3-ctrl/public/puls3-agent.apk`)
- `.vercel/`

## License

Released under the [MIT License](LICENSE).
