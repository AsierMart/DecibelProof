# DecibelProof — Google Play Store Listing & Monetization Setup

## 1. Google Play Billing v8 Products (`com.asiermart.decibelproof`)

Create these exact products in **Google Play Console → Monetize → Products**:

1. **Subscription (`SUBS`)**
   - **Product ID:** `decibelproof_pro`
   - **Base Plan 1:** `weekly` — **4,99 € / week** (auto-renewing)
   - **Base Plan 2:** `annual` — **29,99 € / year** (auto-renewing) + **Introductory Offer: 3-day free trial** (`P3D`)
2. **One-Time Product (`INAPP`)**
   - **Product ID:** `decibelproof_pro_lifetime` — **39,99 €** (non-consumable lifetime unlock)

## 2. Signing & Integrity Checklist

- Upload Keystore generated at `upload-keystore.jks` (gitignored, credentials stored locally in `keystore.properties`).
- **Upload Key SHA-256:** `CD:E7:C7:E5:17:23:C1:0C:D0:19:0C:7D:4B:8D:96:F2:AD:EC:14:3D:14:8D:A3:2E:22:20:E9:D8:85:50:95:D9`
- After creating the app in Play Console and uploading your first signed `app-release.aab`:
  1. Copy the **Base64 RSA Licensing Public Key** from *Monetize → Monetization setup → Licensing* into `PlayPurchaseVerifier.PLAY_BILLING_PUBLIC_KEY_BASE64`.
  2. Copy the **App Signing Key Certificate SHA-256** (64 lowercase hex chars, no colons) from *Setup → App signing* into `AppIntegrityVerifier.EXPECTED_RELEASE_CERT_SHA256`.
  3. Host `docs/privacy-policy.html` on GitHub Pages / your site and paste its URL into *App content → Privacy policy*.

---

## 3. ASO Store Metadata

### English (`en-US`)
- **App Title (30 chars):** `DecibelProof: Noise Log PDF`
- **Short Description (80 chars):** `Calibrated dBA/dBC sound meter, overnight Night Watch & PDF noise evidence log.`
- **Full Description:**
  Turn noisy neighbor complaints into structured, objective acoustic evidence — 100% offline, with zero ads and zero cloud servers.

  - **Calibrated Sound Level Meter (dBA / dBC):** Real-time IEC 61672 A- and C-weighting, Fast (125 ms) / Slow (1 s), Leq, Lmax, Lmin, live 20-band spectrum, and a Microphone Calibration Assistant.
  - **Crash-Safe Night Watch + 5s Pre-Roll Buffer:** Runs reliably all night with the screen off using a Foreground Service, WakeLock, and progressive ADTS + fsync audio writing. The 5-second circular RAM pre-roll buffer captures sudden bangs, footsteps, or slams BEFORE the trigger threshold fires.
  - **Structured A4 PDF Evidence Reports:** Export multi-page PDF reports with a weekly **Day × Hour Recurrence Heatmap**, WHO threshold checks, incident notes, and **SHA-256** cryptographic integrity hashes for every audio clip — plus CSV spreadsheets and ZIP evidence bundles.

### Español (`es-ES`)
- **Título (30 car.):** `DecibelProof: Ruido Vecinos PDF`
- **Descripción corta (80 car.):** `Sonómetro calibrado dBA/dBC, Guardia Nocturna anti-cortes e informe PDF A4.`
- **Descripción completa:**
  Documenta ruidos vecinales de forma objetiva y estructurada — 100% offline, sin anuncios y sin servidores.

  - **Sonómetro calibrado (dBA / dBC):** Ponderación IEC 61672 A y C, Fast/Slow, Leq, Lmax, Lmin, espectro en vivo y asistente de calibración de micrófono.
  - **Guardia Nocturna anti-cortes + Pre-Roll de 5 s:** Vigila toda la noche con la pantalla apagada gracias a escritura progresiva ADTS + fsync y buffer circular en RAM de 5 s para no perder golpes, pisadas ni fiestas a las 4 AM.
  - **Informes PDF A4 + CSV + ZIP con SHA-256:** Incluye mapa de calor semanal Día × Hora para demostrar recurrencia, límites OMS y huella criptográfica SHA-256 de cada clip de audio.

### Deutsch (`de-DE` — *Lärmprotokoll* High-Intent Market)
- **Titel (30 Zeichen):** `DecibelProof: Lärmprotokoll PDF`
- **Kurzbeschreibung (80 Zeichen):** `Kalibrierter Dezibelmesser, automatische Nachtwache & A4 PDF-Lärmprotokoll.`
- **Vollständige Beschreibung:**
  Erstellen Sie ein strukturiertes, objektives **Lärmprotokoll als PDF** für Vermieter, Hausverwaltung oder Mietminderung — 100% offline und werbefrei.

  - **Kalibrierter Dezibelmesser (dBA / dBC):** Echtzeit-Messung nach IEC 61672 (A/C-Bewertung), Fast/Slow, Leq, Lmax, Lmin, Live-Spektrum und Mikrofon-Kalibrierungsassistent.
  - **Ausfallsichere Nachtwache + 5s Vorlauf-Speicher:** Überwacht die ganze Nacht bei ausgeschaltetem Display (ADTS + fsync + WakeLock). Der 5-Sekunden-Ringspeicher sichert plötzliches Poltern, Trittschall und Türenschlagen noch VOR dem Auslösen der Schwelle.
  - **A4 PDF-Lärmprotokoll + CSV + ZIP mit SHA-256:** Inklusive wöchentlicher **Tag × Stunde-Heatmap**, WHO-Nachtruhe-Grenzwerten und SHA-256 Prüfsummen für jeden Audio-Beweisclip.
