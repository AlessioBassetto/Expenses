# Expenses: architettura (Fase 0, revisione 2)

> Documento di riferimento per le fasi 1–4. Revisione 2: aggiunge widget Home (Glance), scadenze personalizzate, Centro Avvisi unificato e uscita fissa di risparmio. Versioni delle librerie verificate il 17/12/2026 su `dl.google.com/android/maven2` e Maven Central.

## 0. Stato di partenza

| Elemento | Stato |
|---|---|
| Repository `AlessioBassetto/Expenses` | **Pubblico**, ancora vuoto: il commit delle fasi 0–1 esiste solo in locale |
| Codice locale | Fasi 0–1 committate in locale. Fase 2 (motore finanziario, §19) completata, da committare |
| Schema del database | Versione 1, mai installata su nessun telefono: si può modificare direttamente, **senza migrazioni** |
| Toolchain | Android Studio con JDK 25, SDK platform 37.0 e 37.2, build-tools 36, adb, emulatore API 37 |

## 1. Stack

**Kotlin + Jetpack Compose + Material 3 + Room + Jetpack Glance**, confermato. Flutter avrebbe senso solo per avere anche iOS. In più i widget Home in Flutter vanno comunque scritti in codice nativo Android: con Glance sono Compose come il resto dell'app, e condividono gli stessi dati e la stessa logica.

## 2. Principi architetturali

1. **Registro unico.** Ogni euro che si muove è una riga di `movements`. Saldi, debiti, stato dei prestiti e avanzamento obiettivo si calcolano sempre dal registro, non vengono mai salvati.
2. **Scadenze calcolate, non salvate.** Le singole ricorrenze di un abbonamento o di una rata si generano dalla regola (data di inizio + periodicità). Nel database si salvano solo le ricorrenze **già risolte** (pagate, saltate, posticipate), ciascuna con il collegamento al movimento che l'ha pagata.
3. **Motore finanziario puro.** Tutti i calcoli (calendario, avvisi, stipendio, debiti, Dura Realtà, contenuto del widget) stanno nel modulo `:engine`, Kotlin puro senza Android: testabile in millisecondi.
4. **Importi in centesimi `Long`**, percentuali in punti base (`745` = 7,45 %), arrotondamento esplicito al centesimo solo alla fine.
5. **Dati solo in locale.** Nessun permesso di rete: gli aggiornamenti si fanno installando a mano il nuovo APK (§12).
6. **Nessun servizio sempre attivo.** Due soli lavori programmati con WorkManager (§11). Nessun allarme esatto, nessun servizio in primo piano.
7. **Due livelli di impostazioni.** Ciò che descrive le tue finanze sta in Room e finisce nel backup. Ciò che riguarda il dispositivo (blocco, PIN, tema, privacy del widget, notifiche) sta in DataStore e non viene esportato.

## 3. Moduli e struttura cartelle

```
Expenses/
├── .github/workflows/          # ci.yml: test e lint a ogni push
├── gradle/libs.versions.toml
├── docs/ARCHITETTURA.md
├── engine/                     # Kotlin/JVM puro
│   └── src/main/kotlin/.../engine/
│       ├── money/              # Money, formato italiano, tastierino       [Fase 1 ✓]
│       ├── model/              # enum del dominio                          [Fase 1 ✓]
│       ├── ledger/             # regole dei movimenti, prestiti interni    [Fase 1 ✓]
│       ├── text/               # normalizzazione per la ricerca            [Fase 1 ✓]
│       ├── calendar/           # Pasqua, festività, giorni lavorativi, giorno di paga  [Fase 2 ✓]
│       ├── schedule/           # regole di ricorrenza → ricorrenze aperte              [Fase 2 ✓]
│       ├── alerts/             # aggregatore avvisi, urgenza, copertura ("soldi prenotati") [Fase 2 ✓]
│       ├── salary/             # cascata stipendio, quota fissa, sostenibilità, 3 scenari [Fase 2 ✓]
│       ├── debt/               # ammortamento, tasso implicito, simulatore estinzione  [Fase 2 ✓]
│       ├── goal/               # obiettivo: quota fissa basta? quanto manca al mese/settimana/giorno [Fase 2 ✓]
│       ├── budget/             # disponibile reale, giornaliero, istantanea per il widget [Fase 2 ✓]
│       └── reality/            # Dura Realtà                                          [Fase 2 ✓]
└── app/
    ├── schemas/                # schemi Room versionati
    └── src/main/kotlin/.../
        ├── data/               # db, repository, backup, prefs (DataStore)
        ├── domain/             # dati → motore: calendario, panoramica, Dura Realtà   [Fase 2 ✓]
        ├── notifications/      # DailyAlertsWorker, canali
        ├── widget/             # Glance: CompactWidget, ExtendedWidget, WidgetUpdater, MidnightWidgetWorker
        ├── security/           # blocco app, biometria, PIN
        ├── shortcuts/          # shortcut "Nuova spesa"
        └── ui/                 # theme, components, dashboard, movements, quickadd, alerts,
                                # scheduled, debts, reality, salary, goal, settings, lock
```

## 4. Schema del database (versione 1, rivista)

Convenzioni invariate: enum come `TEXT` per nome, date come epoch-day, istanti come epoch-millis, mesi come `yyyymm`. Le regole di coerenza stanno nei repository e nel validatore dei backup (Room non genera vincoli `CHECK`).

**Cosa cambia rispetto alla Fase 1**: `recurring_payments` diventa `scheduled_payments` (abbonamenti + scadenze personalizzate, anche una tantum); nuova tabella `payment_occurrences`; quota fissa di risparmio in `salary_months` e `app_settings`. Il resto resta com'è.

### `categories` (invariata)
Le 8 macro-categorie con `system_key` stabile, `name` modificabile, `is_essential`, `sort_order`, `is_archived`.

### `movements`: il registro unico
| Colonna | Note |
|---|---|
| `id`, `kind` | `EXPENSE`, `INCOME`, `TRANSFER`, `ADJUSTMENT` |
| `amount_cents` | Sempre > 0; la direzione la danno `from_pot` / `to_pot` (`AVAILABLE`, `SAVINGS`) |
| `category_id`, `payment_method`, `is_avoidable`, `note`, `note_search` | Come in Fase 1 (`note_search` = nota senza accenti né maiuscole, per la ricerca) |
| `income_type` | `SALARY`, `OVERTIME`, `THIRTEENTH`, `FOURTEENTH`, `BONUS`, `REFUND`, `OTHER` |
| `salary_year_month` | Su un'entrata: mese di competenza. **Su un trasferimento Disponibile → Fondo: è la quota fissa di quel mese** (al massimo una per mese) |
| `scheduled_payment_id` | Movimento generato da un abbonamento o da una scadenza |
| `external_loan_id`, `loan_payment_type` | Rata (`INSTALLMENT`) o versamento extra (`EXTRA`) |
| `internal_loan_id` | Prelievo o reintegro di un prestito interno |
| `occurred_at`, `local_date`, `created_at`, `updated_at` | |

### `scheduled_payments`: abbonamenti e scadenze personalizzate
| Colonna | Note |
|---|---|
| `id` | |
| `kind` | `SUBSCRIPTION` (abbonamento: costo annualizzato, "da disdire") o `PLANNED` (scadenza personalizzata: assicurazione, bollo, affitto, bollette, tagliando, regalo...) |
| `name`, `note` | |
| `amount_cents`, `is_estimate` | Importo esatto o stimato |
| `category_id` | |
| `start_date` | Prima scadenza gestita dall'app; per una tantum è la data della scadenza |
| `period_unit` / `period_count` | `null` = **una tantum**; altrimenti `MONTH`×1 mensile, `MONTH`×3 trimestrale, `YEAR`×1 annuale, `WEEK`/`DAY`/`MONTH`×n personalizzati |
| `anchor_day` | Giorno di addebito originale (gestisce il 31 nei mesi corti) |
| `end_date` | Facoltativa |
| `status` | `ACTIVE`, `PAUSED`, `ENDED` |
| `marked_to_cancel` | Solo abbonamenti: "da disdire / poco usato" |
| `posting_mode` | `REMIND` (avviso + conferma rapida) o `AUTO_POST` (addebito registrato da solo alla scadenza) |
| `lead_days` | Preavviso di questa scadenza; `null` = preavviso predefinito delle impostazioni |
| `payment_method`, `created_at`, `updated_at` | |

### `payment_occurrences`: stato delle singole ricorrenze (nuova)
Una riga per ogni ricorrenza **risolta**. Le ricorrenze aperte non stanno qui: si calcolano dalla regola togliendo quelle risolte.

| Colonna | Note |
|---|---|
| `id` | |
| `scheduled_payment_id` / `external_loan_id` | Esattamente uno dei due |
| `due_date` | Data originale della ricorrenza (chiave insieme alla sorgente, indice unico) |
| `status` | `PAID`, `SKIPPED` (saltata questo giro), `POSTPONED` |
| `postponed_to` | Nuova data se posticipata |
| `movement_id` | Movimento creato da "Segna come pagato", con l'importo effettivo (anche se diverso dal previsto). `ON DELETE CASCADE`: cancellando il movimento la scadenza torna aperta |
| `resolved_at` | |

Vantaggi: storico completo di cosa è stato pagato, saltato o posticipato; nessun duplicato possibile (indice unico per sorgente e data); l'addebito automatico può girare due volte senza registrare due volte.

### `external_loans` (invariata)
Le rate sono ricorrenze mensili generate da `first_due_date`, `due_day_of_month`, `total_installments`; le prime `paid_before_tracking` contano come già pagate. Registrare una rata risolve la prima ricorrenza aperta.

### `internal_loans` (invariata)
`target_date` facoltativa: se c'è, il reintegro compare nel Centro Avvisi.

### `salary_months`
| Colonna | Note |
|---|---|
| `year_month` | PK |
| `payday_override` | Correzione manuale del giorno di paga |
| `fixed_savings_override_cents` | **Nuova.** `null` = quota fissa standard; `0` = sospesa questo mese; altro valore = quota rettificata |
| `planned_scenario`, `planned_internal_repay_cents`, `planned_external_extra_cents`, `planned_savings_cents`, `plan_confirmed_at` | Piano extra recupero debiti scelto |

### `savings_goals` (invariata)
Obiettivo, scadenza facoltativa, tetto mensile facoltativo per le spese non essenziali.

### `app_settings` (chiave/valore, nel backup)
| Chiave | Esempio |
|---|---|
| `savings.fixed_monthly_cents` | `30000` (300,00 € al mese) |
| `alerts.default_lead_days` | `3`, `7`, `14` o `30` |
| `alerts.notify_hour` | `8` |
| `salary.payday_rule`, `calendar.patron_day` | Ultimo giorno lavorativo; patrono facoltativo |
| `reality.micro_expense_threshold_cents` | Soglia delle micro-spese |

**DataStore (solo dispositivo, fuori dal backup)**: tema, blocco app, hash del PIN, "Nascondi importi nel widget", notifiche, data dell'ultimo backup.

## 5. Valori derivati

| Valore | Definizione |
|---|---|
| Saldo di un salvadanaio | Entrate verso di esso − uscite da esso |
| Periodo di stipendio | Dal giorno di paga al giorno prima del successivo. Lo stipendio arriva a fine mese e deve bastare fino al prossimo: per questo i valori di budget usano questo periodo, le statistiche il mese di calendario |
| Soldi già prenotati (7 / 30 giorni) | Somma delle ricorrenze aperte entro 7 / 30 giorni, scadute incluse |
| Copertura | Rosso se il Disponibile non copre i prossimi 7 giorni, ambra se non copre i 30 |
| **Disponibile reale rimanente** | Saldo Disponibile − impegni aperti fino al prossimo stipendio. La quota fissa è già nel Fondo e le spese fatte sono già scalate |
| Spendibile al giorno | Disponibile reale rimanente ÷ giorni che mancano al prossimo stipendio (oggi incluso) |
| Debito verso il Fondo | Σ capitale − reintegrato dei prestiti interni aperti |
| Esposizione debitoria totale | Capitale residuo dei finanziamenti + debito verso il Fondo (separati e sommati) |
| Avanzamento obiettivo | Saldo reale del Fondo. I soldi prestati a te stesso non contano: compaiono come segmento "da reintegrare" |
| Errori del mese | Σ spese evitabili del mese di calendario |

## 6. Stipendio e uscita fissa di risparmio

1. Il giorno di paga (ultimo giorno lavorativo, salvo correzione del mese) compaiono il banner in app e la notifica. Restano finché lo stipendio di quel mese non viene inserito.
2. Inserisci lo **stipendio nominale** e gli extra facoltativi.
3. Prima di salvare l'app mostra la **cascata**:
   ```
     Stipendio nominale + extra
   − Uscita fissa di risparmio      (standard o rettificata per il mese, sospendibile)
   = Netto dopo risparmio fisso
   − Impegni del periodo            (abbonamenti, rate, scadenze fino al prossimo stipendio)
   = Disponibile reale per vivere   (anche al giorno e alla settimana)
   ```
   Se quota fissa + impegni superano lo stipendio compare l'**avviso di sostenibilità**, con tre scelte: confermare, ridurre la quota del mese, sospenderla.
4. Alla conferma, **in un'unica transazione**: le entrate (stipendio ed extra) e il trasferimento della quota fissa verso il Fondo, marcato con il mese. È un trasferimento: non è una spesa né un errore. Modificare lo stipendio in seguito non crea una seconda quota.
5. Subito dopo, il **piano extra recupero debiti** con i 3 scenari (*Aggressivo*, *Equilibrato*, *Minimo sostenibile*): quanto in più destinare a reintegro del Fondo, extra sui finanziamenti o risparmio aggiuntivo, e in quanti stipendi i debiti arrivano a zero.

**Obiettivo di risparmio**: la quota fissa entra già nel calcolo, senza contarla due volte. Il motore dice se la sola quota fissa basta a raggiungere l'obiettivo entro la scadenza, altrimenti quanto manca in più al mese, alla settimana e al giorno.

## 7. Centro Avvisi

**Sorgenti** (tutte calcolate dal motore `alerts/`):
- ricorrenze aperte di abbonamenti e scadenze personalizzate;
- rate dei finanziamenti;
- reintegri dei prestiti interni con data obiettivo;
- inserimento dello stipendio.

**Urgenza**

| Colore | Quando |
|---|---|
| Rosso | Scaduto e non confermato, oppure in scadenza oggi |
| Ambra intenso | Entro 3 giorni |
| Ambra | Entro il preavviso (predefinito nelle impostazioni, modificabile sulla singola scadenza) |

**Azioni su ogni avviso**
- **Segna come pagato**: crea il movimento collegato (importo modificabile) e registra la ricorrenza come pagata, in una transazione. La prossima ricorrenza compare da sola, perché deriva dalla regola.
- **Posticipa**: sposta solo questa ricorrenza; le successive restano alle date originali.
- **Salta questo giro**: chiude la ricorrenza senza movimento.

**Dove si vede**
- card in cima alla Dashboard;
- campanella con badge nell'intestazione (numero di avvisi scaduti o entro il preavviso);
- "Soldi già prenotati" a 7 e 30 giorni con il controllo di copertura.

## 8. Widget Home (Jetpack Glance)

Due widget distinti nel selettore di Android, entrambi ridimensionabili, con tema scuro e variante chiara. La tabella è il piano iniziale: il contenuto realizzato è descritto nel §20.

| | Compatto (4×2) | Esteso (4×3+) |
|---|---|---|
| Disponibile reale rimanente (grande, verde/ambra/rosso) | ✓ | ✓ |
| Speso questo mese + spendibile al giorno | ✓ | ✓ |
| Prossima scadenza (nome, importo, "OGGI" / "domani" / "tra N giorni") | ✓ | ✓ |
| Pulsante `+ Spesa` | ✓ | ✓ |
| Fondo Risparmio (con prestiti interni) e quota fissa del mese | | ✓ |
| Debito totale residuo | | ✓ |
| Errori del mese | | ✓ |
| Prossime 2–3 scadenze con colore di urgenza | | ✓ |

**Aggiornamento**
- **Immediato a ogni modifica dei dati.** Un osservatore sulle tabelle Room (InvalidationTracker) aggiorna i widget dopo qualsiasi scrittura (spesa, stipendio, pagamento, ripristino), raggruppando le modifiche ravvicinate. Nessun repository deve ricordarsi di farlo. Le impostazioni in DataStore (privacy, tema) aggiornano il widget esplicitamente.
- **A mezzanotte.** Un lavoro WorkManager che si riprogramma da solo aggiorna i conti alla rovescia ("tra 2 giorni" → "domani" → "oggi"). Se il telefono è in risparmio energetico profondo, parte alla prima finestra utile, comunque appena il telefono si risveglia.
- **Calcolo condiviso.** Il contenuto viene dal motore (`budget/`), lo stesso che usa la Dashboard: widget e app non possono mostrare numeri diversi.

**Privacy**
- "Nascondi importi nel widget" sostituisce le cifre con `••• €`.
- Con il blocco app attivo gli importi sono nascosti in automatico (disattivabile).

**Collegamenti diretti** (intent espliciti, nessuno schema URL pubblico)
- `+ Spesa` → inserimento rapido;
- saldo → Dashboard;
- scadenza → dettaglio dell'avviso.

Con il blocco attivo si passa prima dallo sblocco, tranne per l'inserimento rapido se è abilitato "Inserimento rapido senza sblocco".

## 9. Inserimento rapido (obiettivo: meno di 5 secondi)

- Activity leggera dedicata.
- Tastierino a riempimento da destra.
- Griglia 4×2 delle categorie: un tocco salva.
- Interruttore "Evitabile" e Note sempre visibili.
- Si apre da: shortcut sull'icona (pressione prolungata → *Nuova spesa*), pulsante `+ Spesa` dei widget, tab centrale `+ Rapido`.

## 10. Navigazione

Barra inferiore: **Dashboard / Movimenti / + Rapido / Debiti & Fondo / Dura Realtà**. Nell'intestazione: campanella (Centro Avvisi, con badge) e Impostazioni. Abbonamenti, scadenze personalizzate, stipendio e obiettivo si raggiungono da Dashboard e Debiti & Fondo.

## 11. Lavoro in background

| Lavoro | Quando | Cosa fa |
|---|---|---|
| `DailyAlertsWorker` | Ogni giorno all'ora scelta (predefinita 09:00) | Registra gli addebiti automatici scaduti (senza duplicati); invia **una sola notifica raggruppata** per le scadenze nel giorno di preavviso e nel giorno di scadenza; ricorda lo stipendio |
| `MidnightWidgetWorker` | Subito dopo mezzanotte | Aggiorna i widget e si riprogramma per la notte dopo |

WorkManager si riprogramma da solo dopo un riavvio. Canali di notifica: "Stipendio", "Scadenze", "Backup". Permesso `POST_NOTIFICATIONS` chiesto al primo avvio.

## 12. Aggiornamenti

Si installa a mano il nuovo APK sopra il vecchio: Android conserva tutti i dati se la chiave di firma è la stessa.
Il controllo aggiornamenti da GitHub Releases previsto all'inizio è stato realizzato e poi tolto nella Fase 4,
su richiesta: niente rete, niente chiavi da gestire. Dettagli nel §21.

## 13. Backup e ripristino (invariato, più le nuove tabelle)

- JSON leggibile, oppure `.expbak` cifrato (AES-256-GCM, chiave PBKDF2-HMAC-SHA256 a 600.000 iterazioni).
- Validazione completa prima di toccare il database, copia di sicurezza dei dati attuali (ultime 3), sostituzione in un'unica transazione.
- Il validatore controlla anche `payment_occurrences` (una sola sorgente, nessun duplicato, movimento esistente e collegato alla stessa scadenza) e che ogni mese abbia al massimo una quota fissa.
- Le impostazioni del dispositivo (DataStore) restano fuori dal backup.

## 14. Sicurezza e privacy

| Misura | Dettaglio |
|---|---|
| Rete | Nessun permesso di rete |
| Backup automatico Google | Disattivato (`allowBackup="false"` e `dataExtractionRules` che escludono tutto) |
| Database | Nella sandbox dell'app, protetto dalla cifratura del telefono |
| Blocco app | Biometria con ripiego sul PIN del telefono, PIN dedicato facoltativo, blocco dopo N secondi in background |
| Widget | Importi nascosti a richiesta e in automatico con il blocco attivo |
| Schermo protetto | `FLAG_SECURE` facoltativo |
| Repository pubblico | `.gitignore` esclude keystore, backup, database, `local.properties`; secret scanning e push protection attivabili nelle impostazioni del repository |

## 15. Librerie

| Componente | Versione |
|---|---|
| AGP / Kotlin / KSP / Gradle | 9.5.3 / 2.5.0 / 2.3.16 / 9.9.4 |
| SDK | `minSdk 26`, `compileSdk 37.2`, `targetSdk 37` |
| Compose BOM (Material 3) | 2026.12.00 |
| **Glance** (`glance-appwidget`, `glance-material3`) | **1.2.0** (ultima stabile) |
| Room | 2.8.5 |
| WorkManager | 2.12.0 |
| Biometric | 1.4.0 |
| DataStore | 1.3.0 |
| Navigation 3 | 1.2.2 |
| Lifecycle / Activity / Core | 2.11.1 / 1.13.0 / 1.20.0 |
| kotlinx-serialization / coroutines | 1.13.0 / 1.11.0 |
| Test | JUnit 6.1.3 (motore), JUnit 4 + Robolectric 4.18.1 (app) |

Escluse di proposito: Hilt, Retrofit/OkHttp, Firebase e qualunque analytics, librerie di grafici, `material-icons-extended`, SQLCipher.

## 16. Strategia di test

- **Motore** (Fase 2): ultimo giorno lavorativo (festività fisse, Pasqua e Pasquetta, 4 ottobre dal 2026, patrono); ricorrenze (31 nei mesi corti, una tantum, posticipate, saltate, scadute); urgenza e copertura; cascata stipendio con stipendio insufficiente, quota sospesa o rettificata; spese da 0,01 €; prestiti interni parzialmente rientrati; contenuto del widget e testi "oggi / domani / tra N giorni".
- **App**: transazioni di "Segna come pagato" e "Registra stipendio" (tutto o niente, nessun duplicato); cancellare il movimento riapre la scadenza; backup e ripristino delle nuove tabelle.
- **Fase 3**: addebiti automatici (una volta sola, mai lo storico precedente alla creazione); regole delle notifiche (giorni chiave, preavviso per voce, stipendio, promemoria backup); scoperto calcolato solo sulla parte non coperta dal saldo.
- **Widget, notifiche, biometria, aggiornamento installando il nuovo APK**: verifica sul telefono reale con `docs/CHECKLIST_TELEFONO.md`.

## 17. Impatto sul codice della Fase 1

Lo schema non è mai stato installato, quindi resta alla versione 1 senza migrazioni. Le modifiche:
1. `recurring_payments` → `scheduled_payments`: tipi `SUBSCRIPTION`/`PLANNED`, una tantum, `start_date` al posto di `next_due_date`, `lead_days` facoltativo, `posting_mode` `REMIND`/`AUTO_POST`.
2. Nuova tabella `payment_occurrences`, con DAO e repository: segna pagato, salta e posticipa in un'unica transazione con il movimento.
3. `movements.recurring_payment_id` → `scheduled_payment_id`; regole aggiornate per la quota fissa (`salary_year_month` su trasferimento Disponibile → Fondo).
4. `salary_months.fixed_savings_override_cents` e operazione atomica "registra stipendio + quota fissa".
5. Backup e validatore estesi alle novità; test aggiornati e nuovi.

## 18. Decisioni prese salvo diversa indicazione

1. Stack Kotlin + Compose + Material 3 + Room + Glance.
2. Repository **pubblico** (è già così). Il controllo aggiornamenti previsto all'inizio è stato tolto nella Fase 4 (§12).
3. Valori di budget calcolati sul **periodo di stipendio** (da un giorno di paga al successivo), statistiche sul mese di calendario.
4. Abbonamenti e scadenze personalizzate in un'unica tabella; le singole ricorrenze calcolate dalla regola.
5. Due widget distinti (Compatto ed Esteso), entrambi ridimensionabili.
6. Importi del widget nascosti in automatico quando il blocco app è attivo.
7. Una sola notifica raggruppata al giorno, all'ora scelta.
8. Quota fissa trasferita al Fondo alla conferma dello stipendio, dopo aver mostrato cascata ed eventuale avviso di sostenibilità.
9. `applicationId` `it.alessiobassetto.expenses`, `minSdk 26`, DI manuale, database non cifrato con backup cifrabile, inserimento rapido senza sblocco attivo di default.

## 19. Fase 2: regole del motore finanziario

Tutte nel modulo `:engine`, coperte da test. L'app le usa tramite `domain/` (`CalendarService`, `OverviewService`, `RealityService`), che leggono il database e non scrivono mai.

**Calendario e stipendio**
- Pasqua con l'algoritmo di Meeus/Jones/Butcher; giorno di paga = ultimo giorno lavorativo, salvo correzione del mese. Patrono nel formato `MM-GG`, validato al salvataggio.
- Cascata: stipendio + extra − quota fissa − impegni del periodo = disponibile per vivere (al giorno e alla settimana per difetto). Se quota + impegni superano lo stipendio: avviso con l'ammanco e la quota massima sostenibile.
- Piano extra recupero debiti: margine = disponibile per vivere − spesa variabile media degli ultimi 3 periodi completi (solo periodi iniziati dopo la prima spesa registrata; senza storico nessun extra). *Aggressivo* 90 % del margine sui debiti; *Equilibrato* 60 %, due terzi debiti e un terzo risparmio; *Minimo sostenibile* 30 % sui debiti. Ordine: prima il reintegro del Fondo, poi il finanziamento con il tasso più alto.

**Ricorrenze e avvisi**
- Addebito il 31 → ultimo giorno nei mesi più corti; il giorno abituale (`anchor_day`) può differire dalla prima data.
- Urgenza: rosso se scaduto o oggi, ambra intenso entro 3 giorni, ambra entro il preavviso (predefinito **7 giorni**).
- "Segna pagato", "Salta" e "Posticipa" accettano solo date vere della regola attuale. Le ricorrenze già chiuse restano come storico anche se la regola cambia: il backup non le ricontrolla sulla regola.
- **Ogni rata registrata chiude una ricorrenza del piano**: quella indicata o la prima ancora aperta. Così Centro Avvisi e riepilogo del finanziamento non possono divergere. Il collegamento di un pagamento a un finanziamento (e rata/extra) non si cambia: si cancella e si registra di nuovo.

**Debiti**
- Ammortamento alla francese; se il TAN manca, tasso implicito ricavato da importo, rata e numero di rate.
- Capitale residuo (quanto serve oggi per chiudere) separato dal costo residuo (quanto pagherai ancora con le rate). Il residuo da estratto conto ha la precedenza sulla stima.
- Simulatore di estinzione anticipata: mesi e interessi risparmiati, penale limitata all'1 % se mancano più di 12 mesi, allo 0,5 % altrimenti.

**Obiettivo e budget**
- L'obiettivo conta la quota fissa una volta sola: dice se basta da sola entro la scadenza, altrimenti l'extra al mese, alla settimana e al giorno (arrotondato per eccesso). Avanzamento sul saldo reale del Fondo, con i prestiti interni mostrati a parte.
- Colore del disponibile: rosso sotto zero, ambra se più lento del ritmo previsto dal disponibile per vivere, verde altrimenti.

**Dura Realtà**
- Classifiche, micro-spese e leve sugli ultimi 90 giorni (mai prima della prima spesa); giorni bruciati e verdetto sul mese di calendario.
- Micro-spese: fino a 10 € (modificabile), almeno 3 volte, raggruppate per nota; proiezione annua = totale × 365 ÷ giorni analizzati.
- Giorni di stipendio bruciati: spese evitabili e abbonamenti "da disdire" ÷ (stipendio nominale ÷ giorni lavorativi del mese), in decimi.
- Verdetto: variazione netta del Fondo nel mese contro quanto serve per l'obiettivo e contro il piano debiti confermato.
- Leve: disdire gli abbonamenti segnati, eliminare le spese evitabili, dimezzare "Fuori casa & Svago" non evitabile; senza doppi conteggi; per ognuna euro/anno e mesi prima senza debiti.

## 20. Fase 3: interfaccia, widget, notifiche e sicurezza

**Struttura dell'app**
- `AppContainer` (DI manuale) espone il database, i servizi di `domain/` e `dataChanges`, il flusso delle invalidazioni Room: ogni schermata e il widget si ricalcolano dopo qualsiasi scrittura, senza che i repository debbano avvisare.
- Le schermate leggono con `rememberLive` (si ferma quando l'app va in background) e scrivono con `Actions.run`, che esegue nello scope dell'app e mostra l'esito in una snackbar. Una scrittura non si perde se si cambia schermata.
- Navigazione con Navigation 3: una pila di destinazioni tipizzate. Widget e notifiche aprono l'app con intent espliciti (`DeepLinks`), mai con schemi URL pubblici.
- Impostazioni del dispositivo (tema, blocco, PIN, privacy del widget, ora della notifica, ultimo backup) in DataStore, fuori dal backup.

**Schermate**: Dashboard, Movimenti (ricerca e filtri), inserimento rapido, Debiti & Fondo (con form del finanziamento e simulatore), Dura Realtà e Muro degli Errori, Centro Avvisi (azioni Segna come pagato, Posticipa, Salta), elenco e form di abbonamenti e scadenze, Stipendio e quota fissa (cascata dal vivo, correzione del giorno di paga, rettifica del mese, tre scenari), Obiettivo, Impostazioni, Categorie, Backup e ripristino.

**Widget realizzati** (`SizeMode.Exact`: il contenuto si adatta alla dimensione reale)
- Compatto: disponibile reale con colore di salute, al giorno e giorni allo stipendio, badge degli avvisi, prossima scadenza, `+ Spesa`.
- Esteso: in più "Soldi già prenotati" a 7 e 30 giorni colorati per copertura, Fondo, debito totale e fino a 3 scadenze (4 se il widget è alto almeno 220 dp).
- I dati si caricano prima di disegnare e poi seguono `dataChanges` e le impostazioni; aggiornamento immediato dopo ogni modifica (raggruppato in 500 ms) e a mezzanotte.

**Notifiche** (una sola al giorno per tipo, all'ora scelta, predefinita 09:00)
- Scadenze nei giorni chiave: il giorno del preavviso (della voce o predefinito), 3 giorni prima, il giorno prima, il giorno stesso e il giorno dopo se non è ancora pagata. Con una sola scadenza il tocco apre quell'avviso.
- Stipendio da inserire: il giorno di paga e 1, 3 e 7 giorni dopo, finché non è registrato.
- Promemoria backup il primo del mese se l'ultimo è più vecchio di 30 giorni.
- Visibilità privata: sulla schermata di blocco compare solo una versione senza importi.

**Addebiti automatici** (`AutoPostService`, all'avvio e nel lavoro giornaliero)
- Per abbonamenti e scadenze in modalità automatica, e per i finanziamenti con addebito automatico, registra le ricorrenze arrivate a scadenza con la stessa transazione di "Segna come pagato": una volta sola, anche se il lavoro gira più volte.
- Non ricostruisce mai lo storico: parte dalla data di creazione della voce (per i finanziamenti, dalle rate non già pagate prima del tracciamento).

**Copertura dei soldi prenotati**: lo scoperto è la parte del prenotato che il saldo positivo non copre. Con saldo negativo è tutto il prenotato; senza niente di prenotato non c'è scoperto, nemmeno con il saldo sotto zero.

**Stipendio inserito in ritardo**: il movimento vale dal giorno di paga, così stipendio e quota fissa cadono nel periodo giusto.

**Blocco app**
- Biometria o blocco schermo del telefono, oppure PIN dedicato da 4 a 8 cifre salvato solo come PBKDF2-HMAC-SHA256 (120.000 iterazioni, sale casuale), verificato fuori dal thread della UI. Dopo 5 tentativi errati, attesa di 30 secondi.
- Si blocca dopo il tempo scelto in background (subito, 30 s, 1 min, 5 min). Selettori di file e impostazioni di sistema aperti dall'app hanno 10 secondi di tolleranza, così tornando non si chiede di nuovo lo sblocco.
- L'inserimento rapido dal widget e dalla scorciatoia può restare libero: non mostra saldi. `QuickAddActivity` non è esportata; la scorciatoia statica la apre con un intent esplicito.
- Schermo protetto (`FLAG_SECURE`) facoltativo; importi del widget nascosti a richiesta o in automatico con il blocco attivo.

**Lavoro in background**: catene WorkManager a esecuzione singola che si riprogrammano da sole (`KEEP` all'avvio, `REPLACE` quando cambia l'ora, `APPEND_OR_REPLACE` dal lavoro stesso). Nessun vincolo di rete.

**Permessi**: `POST_NOTIFICATIONS` e `USE_BIOMETRIC` (con `USE_FINGERPRINT`, aggiunto dalla libreria per i telefoni più vecchi), più quelli che WorkManager e Glance aggiungono da soli (`WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`). Nessun permesso di rete: `ACCESS_NETWORK_STATE`, portato da WorkManager, è rimosso dal manifest. Nessun accesso a internet (§21).

**Passato alla Fase 4** (§21): APK di release, istruzioni di installazione e aggiornamento, checklist di widget, scorciatoia e notifiche sul telefono reale.

## 21. Fase 4: APK, installazione e aggiornamento

**Versione**: un solo valore, `expenses.versionName` in `gradle.properties` (MAJOR.MINOR.PATCH, con MINOR e PATCH fino a 99). Il `versionCode` vale MAJOR·10000 + MINOR·100 + PATCH, quindi cresce da solo: ogni APK nuovo si installa sopra il precedente.

**Firma**: la build di release (R8, risorse ridotte, non debuggable) è firmata con la chiave di debug del PC (`~/.android/debug.keystore`, creata da Android Studio). Nessun keystore da creare, nessuna password, niente nel repository. Limite accettato: cambiando PC serve copiare quel file, altrimenti si passa da backup → disinstallazione → installazione → ripristino.

**Niente controllo aggiornamenti**: la prima versione della Fase 4 aveva un controllo da GitHub Releases (download con verifica SHA-256 e installazione con `PackageInstaller`) e un workflow di release firmata. Sono stati tolti su richiesta, insieme ai permessi `INTERNET` e `REQUEST_INSTALL_PACKAGES`. All'avvio l'app cancella il lavoro e il canale di notifica rimasti da quella versione, se presenti.

**CI**: `.github/workflows/ci.yml` esegue a ogni push su `main` e a ogni pull request i test del motore e dell'app, il lint e la build di debug. Nessun secret.

**Documentazione**: `README.md` con i comandi per creare, installare e aggiornare l'APK; `docs/CHECKLIST_TELEFONO.md` con le prove da fare sul telefono vero.
