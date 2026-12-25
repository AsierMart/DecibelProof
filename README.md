# DecibelProof

**Calibrated Sound Level Meter (dBA/dBC) + Crash-Safe Overnight Noise Evidence Logger (PDF / CSV / ZIP)**  
- **Application ID:** `com.asiermart.decibelproof`
- **Privacy:** 100% offline (`INTERNET` & `ACCESS_NETWORK_STATE` stripped from merged manifest), zero ads, zero telemetry.
- **Play Store Standards:** `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, `billing-ktx:8.0.0`, Edge-to-Edge (`enableEdgeToEdge()` + `WindowInsetsCompat`), 16 languages (including localized German *Lärmprotokoll*), and verified **16 kB** ELF `PT_LOAD` alignment (`3.41 MB` release AAB).

## Key Architecture

- **`dsp/WeightingFilter.kt` & `dsp/AcousticDspEngine.kt`** — Real-time IEC 61672-1 A-weighting (`dBA`) and C-weighting (`dBC`) bilinear IIR filter cascade normalized to 0 dB at 1 kHz, Fast (125 ms) / Slow (1 s), `Leq`, `Lmax`, `Lmin`, 20-band Goertzel spectrum, and rolling timeline.
- **`dsp/CircularPcmPreRollBuffer.kt` & `dsp/NoiseThresholdDetector.kt`** — 5-second circular RAM pre-roll buffer + hysteresis/impulse threshold detector with WHO Day/Night presets (`35 / 45 / 55 dBA` + custom).
- **`recording/AdtsHeaderWriter.kt` & `recording/CrashSafeIncidentEncoder.kt`** — Reuses SafeRecord's crash-safe AAC-LC ADTS + periodic `fsync` + chunk rotation engine so abrupt overnight power loss never corrupts captured clips.
- **`service/NightWatchService.kt`** — Foreground service (`FOREGROUND_SERVICE_TYPE_MICROPHONE`) + `PARTIAL_WAKE_LOCK` for screen-off overnight monitoring and instant manual incident logging.
- **`data/IncidentJournalRepository.kt`** — Atomic local storage, automatic recovery of interrupted clips (`RECOVERED`), ADTS stitching, SHA-256 clip integrity hashing, and weekly 7 × 24 Day × Hour recurrence heatmap (`HeatmapBuilder`).
- **`export/NoiseReportPdfGenerator.kt`, `CsvExporter.kt`, `EvidenceZipPackager.kt`** — Native A4 `PdfDocument` generator (cover + KPIs + Day × Hour heatmap + incident table + SHA-256 appendix; watermarked preview on Free, clean export on Pro), Excel-ready UTF-8 CSV, and ZIP evidence bundle with `checksums.sha256`.
- **`billing/EntitlementManager.kt`** — Google Play Billing `8.0.0` supporting `decibelproof_pro` (`weekly` / `annual` with 3-day trial) and `decibelproof_pro_lifetime` (`INAPP`), with offline RSA + device-bound receipt seal verification and zero demo unlock buttons in release builds.

## Play Console Setup Before Publishing

1. Create subscription **`decibelproof_pro`** with base plans **`weekly`** (`4,99 €`) and **`annual`** (`29,99 €` + 3-day free trial offer).
2. Create one-time product **`decibelproof_pro_lifetime`** (`39,99 €`).
3. Paste your Play Console RSA Licensing public key into `PlayPurchaseVerifier.PLAY_BILLING_PUBLIC_KEY_BASE64` and App Signing SHA-256 fingerprint into `AppIntegrityVerifier.EXPECTED_RELEASE_CERT_SHA256`.
4. Add `keystore.properties` at the project root for release signing and host `docs/privacy-policy.html`.

## Build & Test

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug bundleRelease
```
