# Checklist di prova sul telefono

Da fare con la **build di release firmata** installata sul telefono vero: è quella ottimizzata da R8 e
l'unica che può ricevere aggiornamenti. Spunta le voci man mano; se qualcosa non torna, annota cosa hai fatto,
cosa ti aspettavi e cosa è successo.

Consiglio: prima di iniziare scegli in Impostazioni → Notifiche il primo orario ancora da venire tra quelli
proposti (7, 8, 9, 12, 18, 20), così le prove delle notifiche arrivano in giornata.

## 1. Installazione e primo avvio

- [ ] L'APK si installa; icona e nome "Expenses"; si apre in tema scuro senza lampi bianchi.
- [ ] Android 13+: all'avvio chiede il permesso per le notifiche. Negandolo l'app funziona comunque.
- [ ] Impostazioni → Versione mostra la versione attesa.
- [ ] Con il controllo aggiornamenti spento, Impostazioni di Android → App → Expenses → Utilizzo dati: 0 B.

## 2. Uso di base

- [ ] Stipendio del mese inserito: la quota fissa finisce nel Fondo e la Dashboard mostra il disponibile reale.
- [ ] "+ Rapido": una spesa in meno di 5 secondi (importo, categoria, salva).
- [ ] Una spesa segnata come errore compare nel Muro degli Errori.
- [ ] Un abbonamento compare nel Centro Avvisi (campanella); "Segna come pagato" aggiorna il saldo.
- [ ] Ruotando il telefono in un modulo a metà compilazione, i dati scritti restano.
- [ ] Tutte le schede e le pagine delle Impostazioni si aprono senza chiusure improvvise.

## 3. Widget

- [ ] Tieni premuto sulla Home → Widget → "Expenses · compatto" e "Expenses · esteso": si aggiungono entrambi.
- [ ] I numeri coincidono con la Dashboard (disponibile reale, quanto spendere al giorno, prossima scadenza).
- [ ] "+ Spesa" dal widget apre solo il tastierino; salvata la spesa torna alla Home e il widget si aggiorna in pochi secondi.
- [ ] Toccando una scadenza del widget esteso si apre il Centro Avvisi su quella voce.
- [ ] Ridimensionando il widget il contenuto si adatta senza testo tagliato male.
- [ ] Impostazioni → "Nascondi importi nel widget Home": le cifre diventano ••• €.
- [ ] Con il blocco app attivo e "Nascondi in automatico con il blocco attivo", il widget non mostra cifre.
- [ ] Il giorno dopo (passata la mezzanotte) "domani" diventa "oggi" senza aprire l'app.
- [ ] Dopo il riavvio del telefono i widget ci sono ancora e mostrano dati aggiornati.

## 4. Scorciatoia

- [ ] Tieni premuta l'icona dell'app → "Nuova spesa rapida" apre il tastierino.
- [ ] Trascinata sulla Home come icona a sé, funziona allo stesso modo.
- [ ] Con il blocco attivo e "Inserimento rapido senza sblocco" spento, chiede prima lo sblocco.

## 5. Notifiche

- [ ] Una scadenza personalizzata per domani: all'ora scelta arriva una notifica con nome, importo e data.
- [ ] Sulla schermata di blocco la notifica mostra solo "Hai scadenze da guardare", senza importi.
- [ ] Toccandola, l'app chiede lo sblocco (se attivo) e apre la voce nel Centro Avvisi.
- [ ] Nel giorno di paga, senza stipendio inserito: arriva il promemoria; toccandolo si apre lo stipendio del mese.
- [ ] Un addebito automatico scaduto viene registrato da solo e segnalato nella notifica.
- [ ] Dopo un riavvio del telefono la notifica del giorno dopo arriva lo stesso.
- [ ] Dopo una notte con il telefono fermo (risparmio energetico) la notifica del mattino arriva.
      Su Xiaomi, Huawei, Oppo e alcuni Samsung potrebbe servire: Impostazioni → App → Expenses → Batteria → Senza restrizioni.
- [ ] Spegnendo "Notifiche" nelle Impostazioni dell'app non arriva più nulla.

## 6. Blocco e biometria

- [ ] Attivato il blocco app, alla riapertura chiede impronta o volto.
- [ ] Annullando la biometria si può usare il blocco schermo del telefono (o il PIN dedicato, se impostato).
- [ ] PIN dedicato: 5 tentativi sbagliati bloccano per 30 secondi.
- [ ] "Blocca dopo 30 s": uscendo per meno di 30 secondi non chiede lo sblocco, oltre sì.
- [ ] Scegliendo un file per il backup l'app non si blocca al ritorno.
- [ ] "Schermo protetto": screenshot impossibili e anteprima nera tra le app recenti.

## 7. Backup e ripristino

- [ ] Esporta un backup cifrato nella cartella Download; il file `.expbak` si copia sul PC.
- [ ] Ripristino con passphrase sbagliata: messaggio d'errore, nessun dato toccato.
- [ ] Ripristino con la passphrase giusta: riepilogo, conferma, dati tornati identici.
- [ ] Il primo del mese, senza backup da oltre 30 giorni, arriva il promemoria.

## 8. Aggiornamenti

- [ ] Impostazioni → Aggiornamenti: controllo settimanale spento, "Ultimo controllo: mai".
- [ ] "Controlla aggiornamenti" in modalità aereo: "Nessuna connessione con GitHub…".
- [ ] Senza release pubblicate: "Sul repository non c'è ancora nessuna release pubblicata".
- [ ] Pubblicata una versione più nuova (vedi README): compare "Disponibile la versione …" con le novità.
- [ ] Al primo tentativo chiede "Consenti l'installazione": il permesso si concede e si torna nell'app.
- [ ] "Scarica e installa": barra di avanzamento, poi la finestra di conferma di Android.
- [ ] Confermato, l'app si riapre aggiornata (Impostazioni → Versione) e **tutti i dati sono ancora lì**.
- [ ] Con la build di debug installata, l'aggiornamento viene fermato con il messaggio sulla chiave diversa.
- [ ] Controllo settimanale acceso: alla versione nuova arriva una sola notifica, non una a settimana.
