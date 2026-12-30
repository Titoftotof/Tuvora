<div align="center">

  <img src="assets/brand/app_logo_wordmark.png" alt="Tuvora" width="300" />
  <br />
  <br />

  <p>
    A modern Android TV media player powered by the Stremio addon ecosystem.
    <br />
    Stremio Addon ecosystem • Android TV optimized • Playback-focused experience
  </p>

</div>

## About

Tuvora TV is a modern media player designed specifically for Android TV.

It acts as a client-side playback interface that can integrate with the Stremio addon ecosystem for content discovery and source resolution through user-installed extensions.

Built with Kotlin and optimized for a TV-first viewing experience.

## Installation

### Android TV

Download the latest APK from [GitHub Releases](https://github.com/Titoftotof/Tuvora/releases/latest) and install on your Android TV device.

## Personal backend and QR deployment

The Android variants and both web forms target project `athgklmjipltuskdfvov`. Set only its public `SUPABASE_ANON_KEY` in local.properties. Never use a privileged key. Old endpoint overrides have no effect.

1. Enable Supabase Cron on the personal project. Apply [iptv_pairing.sql](supabase/iptv_pairing.sql) in the SQL editor as project owner. Check the named job `cleanup-iptv-pairings` runs every minute. A missing scheduler aborts installation. The SQL test file is for a disposable database only.
2. Run `node --test tests/qr-pages.test.mjs` and deploy the root `web/` directory through GitHub Pages **before** distributing the APK. Both [TV login](https://titoftotof.github.io/Tuvora/tv-login/) and [playlist pairing](https://titoftotof.github.io/Tuvora/iptv-pairing/) read codes from URL fragments. Older query links are accepted during rollout.
3. Test a new code, expiry and pickup with dummy data. Verify the previous workspace before upgrading. An existing personal workspace is reused. A former official workspace remains separate, including its credentials and playlists.

## Development

### Prerequisites

- Android Studio (latest version)
- JDK 17+
- Android SDK (API 36)
- Gradle 8.0+

### Setup

```bash
git clone https://github.com/Titoftotof/Tuvora.git
cd Tuvora
```

### Local QR checks

Run these commands from the project root with Node.js. The SQL test uses a disposable PostgreSQL instance and a simulated Cron scheduler. It executes the scheduled SQL directly.

```bash
node --test tests/qr-pages.test.mjs
npm install --prefix build/qr-validation --ignore-scripts --no-audit --no-fund @electric-sql/pglite@0.3.14
node tests/qr-sql.mjs
```

### Full Debug Build

```bash
./gradlew :app:compileFullDebugKotlin
./gradlew :app:assembleFullDebug
```

## Built With

* Kotlin
* Jetpack Compose & TV Material3
* ExoPlayer / Media3
* Hilt (Dependency Injection)
* Retrofit (Networking)
* Gradle
