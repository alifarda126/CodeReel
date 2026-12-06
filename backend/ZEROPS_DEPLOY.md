# Panduan Deploy Backend Pribadi CodeReel ke Zerops

Backend ini adalah server **Rust (`Axum`) + PostgreSQL** minimalis tanpa langganan Pro, tanpa billing, dan tanpa iklan — khusus untuk penggunaan pribadi.

## Fitur Keamanan Pribadi
- **`ALLOWED_EMAILS` Whitelist**: Hanya email Google milikmu yang diizinkan masuk; orang lain yang mengakses URL server otomatis ditolak (`403 Forbidden`).
- **RFC 7636 S256 PKCE**: Kode login diverifikasi menggunakan SHA-256 verifier sebelum JWT ditandatangani.
- **Revokasi JWT saat Logout**: Token yang sudah keluar dicatat di tabel `revoked_tokens`.
- **Zero Hardcoded Secrets**: Semua kredensial (`JWT_SECRET`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `TIKTOK_CLIENT_KEY`, `DATABASE_URL`) dikelola lewat **Zerops Environment Secrets**.

---

## Langkah Deploy ke Zerops (5 Menit)

### 1. Import Project di Dashboard Zerops
1. Buka **Zerops GUI** → pilih **Import a project**.
2. Paste isi [zerops-project-import.yml](zerops-project-import.yml) lalu klik **Import**.
3. Zerops akan otomatis membuat:
   - Service **`db`** (`postgresql@16`, mode `NON_HA` — hemat untuk pemakaian pribadi)
   - Service **`api`** (`rust@stable`, `minContainers: 1`, `maxContainers: 1`, subdomain HTTPS aktif)
   - `JWT_SECRET` dan `PERSONAL_MASTER_KEY` ter-generate acak otomatis.

### 2. Lengkapi Secret Pribadi di Service `api`
Di dashboard Zerops → service **`api`** → **Environment Variables**:
1. Salin URL publik subdomain Zerops kamu (mis. `https://api-xxxx-8080.prg1.zerops.app`) lalu isi ke `PUBLIC_BASE_URL`.
2. Isi `ALLOWED_EMAILS` dengan alamat Gmail milikmu (mis. `nama@gmail.com`).
3. *(Untuk Login Google di HP)* Buat OAuth 2.0 **Web Application** client di Google Cloud Console:
   - **Authorized redirect URI**: `https://<PUBLIC_BASE_URL>/auth/google/callback`
   - Salin `Client ID` → `GOOGLE_CLIENT_ID` dan `Client Secret` → `GOOGLE_CLIENT_SECRET`.
4. *(Opsional, untuk Publish TikTok)* Isi `TIKTOK_CLIENT_KEY` & `TIKTOK_CLIENT_SECRET` dengan redirect URI `https://<PUBLIC_BASE_URL>/tiktok/callback`.

### 3. Deploy Kode dengan `zcli`
Instal [Zerops CLI (`zcli`)](https://docs.zerops.io/references/cli), login, lalu push dari folder `backend/`:

```powershell
zcli login
cd C:\RustAnything\CodeReel\backend
zcli push
```

Tes server sudah aktif:
```powershell
curl https://<PUBLIC_BASE_URL>/health
# {"edition":"personal","ok":true,"service":"codereel-personal-backend","version":"1.0.0"}
```

### 4. Sambungkan APK Android ke Backend Zerops Kamu
Di root proyek `C:\RustAnything\CodeReel\.env` (salin dari `.env.example`):
```env
API_BASE_URL=https://<PUBLIC_BASE_URL>
CODEREEL_MOCK_BACKEND=false
AUTH_REDIRECT_URI=codereel://masuk
OPENROUTER_REDIRECT_URI=codereel://oauth
```
Lalu rebuild APK release (sudah ditandatangani dengan keystore pribadi CodeReel):
```powershell
cd C:\RustAnything\CodeReel\android
.\gradlew.bat assembleRelease
```
Instal `app-release.apk` ke HP — selesai! Semua Login Google, Cloud Backup, koleksi Prompt, dan sinkronisasi konfigurasi provider 9Router (`GET/POST /akun/router-config`, tanpa menyentuh API Key rahasia di Android Keystore) sekarang 100% berjalan di server Zerops milikmu sendiri.
