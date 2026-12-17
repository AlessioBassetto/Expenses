# Expenses

App Android personale per tenere sotto controllo spese, abbonamenti, debiti e risparmio.
Un solo utente, tutto in italiano, tutto sul telefono.

## Privacy

- I dati restano **solo sul telefono**: niente cloud, niente server, niente sincronizzazione, niente analytics.
- L'app non ha il permesso di accedere a internet.
- Il backup è un file (cifrato con passphrase se vuoi) che salvi tu dove preferisci.
- Questo repository contiene solo codice: `.gitignore` esclude backup, database e chiavi.

## Requisiti

- Telefono con Android 8.0 o successivo.
- Per compilare: Android Studio (contiene già il JDK) oppure JDK 17+ con l'Android SDK.

I comandi qui sotto sono per PowerShell, dalla cartella del progetto.

## Creare l'APK

```powershell
.\gradlew.bat :app:assembleRelease
```

Il file è `app\build\outputs\apk\release\app-release.apk`: versione ottimizzata, firmata in automatico con la
chiave di debug che Android Studio tiene in `%USERPROFILE%\.android\debug.keystore`. Non c'è nessun keystore
da creare o da gestire.

## Installare e aggiornare

**Con il cavo USB** (sul telefono: Opzioni sviluppatore → Debug USB):

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\release\app-release.apk
```

**Senza cavo**: copia l'APK sul telefono, aprilo dall'app File e consenti a quell'app di installare app
sconosciute quando Android lo chiede.

**Per aggiornare**: alza `expenses.versionName` in `gradle.properties` (es. da `0.1.0` a `0.2.0`), ricrea l'APK
e installalo sopra quello vecchio con lo stesso comando: i dati restano.

Android accetta l'aggiornamento solo se l'APK è firmato con la stessa chiave. Finché compili sullo stesso PC va
da sé. Se cambi PC, copia anche `%USERPROFILE%\.android\debug.keystore`; altrimenti fai un backup dall'app,
disinstalla, installa il nuovo APK e ripristina il backup.

## Test

```powershell
.\gradlew.bat :engine:test :app:testDebugUnitTest :app:lintDebug
```

GitHub Actions (`.github/workflows/ci.yml`) esegue gli stessi controlli a ogni push. Le prove da fare sul
telefono vero (widget, notifiche, scorciatoia, biometria, backup) sono in
[docs/CHECKLIST_TELEFONO.md](docs/CHECKLIST_TELEFONO.md).

## Struttura

- `engine/`: motore finanziario in Kotlin puro (importi, ricorrenze, avvisi, Dura Realtà), testato sul PC.
- `app/`: l'app Android (Room, Jetpack Compose, widget Glance, notifiche, blocco, backup).
- `docs/ARCHITETTURA.md`: scelte, regole di calcolo e decisioni prese fase per fase.
