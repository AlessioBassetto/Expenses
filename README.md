# Expenses

App Android personale per tenere sotto controllo spese, abbonamenti, debiti e risparmio.
Un solo utente, tutto in italiano, tutto sul telefono.

## Privacy

- I dati restano **solo sul telefono**: niente cloud, niente server, niente sincronizzazione, niente analytics.
- Il backup è un file (cifrato con passphrase se vuoi) che salvi tu dove preferisci.
- L'unica connessione possibile è il **controllo aggiornamenti** su GitHub, spento di default: parte solo
  quando premi "Controlla aggiornamenti" oppure, se lo attivi, una volta a settimana. Non invia dati dell'app.
- Questo repository contiene solo codice: `.gitignore` esclude keystore, password di firma, backup e database.

## Requisiti

- Telefono con Android 8.0 o successivo.
- Per compilare: Android Studio (contiene già il JDK) oppure JDK 17+ con l'Android SDK.

I comandi qui sotto sono per PowerShell, dalla cartella del progetto.

## Build di prova

```powershell
.\gradlew.bat :app:assembleDebug
```

Il file è `app\build\outputs\apk\debug\app-debug.apk`. È firmato con la chiave di debug di Android Studio:
va bene per provare, ma non può aggiornare né essere aggiornato dalla versione di release.

## Firma di release (una volta sola)

1. Crea una cartella per le chiavi, **fuori dal progetto**:

   ```powershell
   New-Item -ItemType Directory -Force "$env:USERPROFILE\chiavi"
   ```

2. Genera il keystore (chiede due password e qualche dato del certificato, anche solo il nome):

   ```powershell
   & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore "$env:USERPROFILE\chiavi\expenses-release.jks" -alias expenses -keyalg RSA -keysize 4096 -validity 10000
   ```

3. Copia `keystore.properties.example` in `keystore.properties` e compila i valori. Il file è ignorato da git.

4. **Salva una copia del keystore e delle password** (password manager, chiavetta). Senza la stessa chiave
   Android rifiuta gli aggiornamenti: resterebbe solo disinstallare, perdendo i dati non salvati in un backup.

## Build di release e installazione

```powershell
.\gradlew.bat :app:assembleRelease
```

Il file firmato è `app\build\outputs\apk\release\app-release.apk`. Senza `keystore.properties` la build esce
non firmata (`app-release-unsigned.apk`) e il telefono non la installa.

**Con il cavo USB** (sul telefono: Opzioni sviluppatore → Debug USB):

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\release\app-release.apk
```

**Senza cavo**: copia l'APK sul telefono, aprilo dall'app File e consenti a quell'app di installare app
sconosciute quando Android lo chiede.

Se sul telefono c'è la build di debug, prima fai un backup dall'app, poi disinstallala: chiavi diverse,
Android non sostituisce l'una con l'altra.

## Pubblicare una nuova versione

1. Alza `expenses.versionName` in `gradle.properties` (es. `0.2.0`). Il `versionCode` si calcola da solo.
2. Fai il commit e crea il tag con la stessa versione:

   ```powershell
   git tag v0.2.0
   ```

   ```powershell
   git push origin main v0.2.0
   ```

3. GitHub Actions (`.github/workflows/release.yml`) esegue i test, firma l'APK e pubblica la release con
   l'APK e il suo `.sha256`.
4. Sul telefono: Impostazioni → Aggiornamenti → Controlla aggiornamenti → Scarica e installa.
   L'app verifica SHA-256, pacchetto, versione e chiave; poi Android chiede conferma e conserva i dati.

**Secrets per GitHub Actions** (repository → Settings → Secrets and variables → Actions):

| Secret | Valore |
|---|---|
| `EXPENSES_KEYSTORE_BASE64` | il keystore in base64 (comando sotto) |
| `EXPENSES_KEYSTORE_PASSWORD` | password del keystore |
| `EXPENSES_KEY_ALIAS` | `expenses` |
| `EXPENSES_KEY_PASSWORD` | password della chiave |

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\chiavi\expenses-release.jks")) | Set-Clipboard
```

Se preferisci non mettere la chiave su GitHub, firma sul PC (sezione precedente) e crea la release a mano
dalla pagina Releases del repository, allegando l'APK. GitHub calcola da sé lo SHA-256 che l'app verifica.

## Test

```powershell
.\gradlew.bat :engine:test :app:testDebugUnitTest :app:lintDebug
```

Le prove da fare sul telefono vero (widget, notifiche, scorciatoia, biometria, backup, aggiornamenti) sono in
[docs/CHECKLIST_TELEFONO.md](docs/CHECKLIST_TELEFONO.md).

## Struttura

- `engine/`: motore finanziario in Kotlin puro (importi, ricorrenze, avvisi, Dura Realtà), testato sul PC.
- `app/`: l'app Android (Room, Jetpack Compose, widget Glance, notifiche, blocco, backup, aggiornamenti).
- `docs/ARCHITETTURA.md`: scelte, regole di calcolo e decisioni prese fase per fase.
