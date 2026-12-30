# Kcal Watch

Widget Android che mostra l'allenamento di oggi e quanto resta da mangiare, nello stile degli
orologi digitali degli anni '90. Funziona da solo sul telefono: non serve un PC acceso né il server
MCP di questo repository.

![Il widget con dati inventati](app/src/main/res/drawable-nodpi/widget_preview.png)

## Cosa mostra

- **Tabella di oggi**, con durata, calorie e passi. Quando è tutta fatta lascia il posto al
  **diagramma** dell'attività: potenza nel tempo, oppure frequenza cardiaca se la potenza manca.
- **Ore e calorie** dell'allenamento, fatte e previste.
- **Calorie spese e mangiate**, divise tra attività e resto della giornata.
- **Ancora da mangiare** oggi.

I tasti: **Detta** ascolta e salva, **Diario** mostra il dettaglio della giornata con carboidrati,
proteine e grassi, **Aggiorna** rilegge subito i dati. Un tocco sul display apre il diario.

## Installare

1. Apri il file APK sul telefono e consenti l'installazione da quella fonte.
2. Se un Samsung la blocca, disattiva *Impostazioni > Sicurezza e privacy > Blocco automatico* per il
   tempo dell'installazione, poi riattivalo.
3. Apri **Kcal Watch** e segui le quattro sezioni delle impostazioni.
4. Tocca **Metti il widget nella schermata Home**, oppure tieni premuto sulla Home e scegli
   *Widget > Kcal Watch*. Nasce 4x5 e si ridimensiona.
5. Tocca **Detta** una volta e consenti l'uso del microfono (*Mentre usi l'app*). Le volte dopo il
   widget ascolta subito.
6. Perché si aggiorni anche a telefono fermo: *Impostazioni > App > Kcal Watch > Batteria > Senza
   restrizioni*.

Serve Android 8 o successivo.

## I tre account

| Account | Cosa serve | Dove |
|---|---|---|
| Intervals.icu | Chiave API | *Impostazioni > Impostazioni sviluppatore* su intervals.icu |
| Strava | ID client e segreto client di una tua applicazione | strava.com/settings/api, con dominio di callback `localhost` |
| Claude | Facoltativo. Una chiave API, a consumo, per stime più precise | platform.claude.com |

Strava serve anche se Intervals riceve già le sue attività: Intervals non può ripassarle ad altre app
e le consegna vuote. Senza Strava il widget funziona, ma quelle attività restano senza dati.

Strava ha annunciato un nuovo indirizzo per la sua API dal 2027. Se quello attuale smettesse di
funzionare, si cambia nelle impostazioni senza reinstallare l'app. Prima controlla quello ufficiale
nel [changelog di Strava](https://developers.strava.com/docs/changelog/).

## Dettare

1. Tocca **Detta** sul widget. Il telefono vibra e il display mostra quello che sente.
2. Parla liberamente, anche a lungo e con pause.
3. Tocca **Stop**. Calorie, macro e valori vengono calcolati e salvati da soli, e il display mostra
   per qualche secondo che cosa ha registrato.

Non si apre nessuna finestra e non c'è niente da confermare. Se te ne dimentichi, la dettatura si
chiude da sola dopo due minuti senza una parola e salva quello che hai detto. In una dettatura puoi
mettere tutto insieme:

> A colazione 60 grammi di avena, 200 ml di latte e una banana. In bici due gel. Peso 70 virgola 4, ho
> dormito sette ore e mezza, bene. RPE 7, gambe pesanti. Ho mal di gola.

| Che cosa dici | Dove va |
|---|---|
| Pasti, distinti tra attività e resto della giornata | Diario sul telefono, con calorie, carboidrati, proteine e grassi |
| Peso, sonno, HRV, battiti a riposo, stanchezza, dolori, stress, umore, motivazione, pressione e altri valori | Benessere di oggi su Intervals. Il peso aggiorna anche il calcolo delle calorie |
| RPE e sensazione | Attività di oggi su Intervals |
| Sintomi, farmaci, riposo, oppure "annota che…" | In coda alle note di oggi su Intervals |
| "Annulla" | Toglie l'ultimo pasto |

- Intervals non lascia modificare le attività arrivate da Strava: in quel caso l'RPE va nelle note del
  giorno. Se l'attività non è ancora arrivata, l'RPE la aspetta fino a sera.
- Senza rete i valori restano in attesa e partono con un aggiornamento successivo.
- Tutto viene salvato nella giornata di oggi.
- Nell'app puoi scrivere la frase invece di dirla e annullare l'ultimo pasto.

**Senza chiave API** legge tutto il telefono, con una tabella di circa 220 alimenti e porzioni
tipiche. Pasta, riso e cereali si intendono pesati a crudo. I valori sono indicativi, non presi da una
banca dati ufficiale. Quello che non riconosce viene detto nel riepilogo, non inventato.

**Con una chiave API** legge Claude, che capisce anche piatti insoliti e frasi complicate. Se Claude
non risponde, subentra il telefono. **Rimuovi la chiave**, nelle impostazioni, riporta al primo modo.

## Come conta

```
spese = metabolismo basale x vita quotidiana + allenamento fatto + allenamento ancora previsto
ancora da mangiare = spese + obiettivo - mangiate
```

- Il metabolismo basale segue la formula di Mifflin-St Jeor.
- Un allenamento previsto conta dall'inizio della giornata. Quando è fatto, il valore reale prende il
  suo posto.
- Un'attività presente su entrambi i siti conta una volta. Si riconosce dal codice Strava oppure da
  orario e durata; per i dati prevale Intervals.
- Se le calorie mancano (di solito in palestra) sono stimate con i MET e segnate come **STIMA**.
- Le calorie degli allenamenti comprendono già un po' di consumo a riposo, circa 1 kcal per kg ogni
  ora. Nelle giornate lunghe il totale è quindi leggermente alto.

Sono stime, non misure: non sostituiscono il parere di un medico o di un nutrizionista.

## Dati e privacy

Le chiavi sono cifrate con l'Android Keystore e i dati dell'app sono esclusi dai backup. L'app parla
solo con Intervals, Strava e, con una chiave, Claude. Il diario dei pasti resta sul telefono; peso,
riposo, sensazioni e note vanno su Intervals perché lo chiedi tu, a voce.

Il microfono è acceso solo tra **Detta** e **Stop**, e una notifica lo segnala. La voce è trasformata
in testo dal servizio di riconoscimento del telefono (Google o Samsung), con le sue regole sulla
privacy. L'app non conserva l'audio.

Con una chiave API a Claude arrivano l'intero testo dettato, quindi anche peso e salute se ne parli, e
l'ora. Mai le attività o il profilo.

Con la chiave API il modello è Claude Opus 5.6, che richiede la conservazione dei dati per 30 giorni.
Se un controllo di sicurezza rifiuta per errore una richiesta, risponde un altro modello Claude.

## Compilare

Servono JDK 17 o successivo e l'SDK Android 36 (`ANDROID_HOME`, oppure `sdk.dir` in
`local.properties`).

```bash
cd android
./gradlew :app:testDebugUnitTest   # disegna anche i widget in app/build/widget e gli schermi in app/build/screens
KCAL_KEYSTORE=/percorso/kcalwatch.keystore KCAL_KEYSTORE_PASSWORD=... ./gradlew :app:assembleRelease
```

Un aggiornamento si installa sopra la versione precedente solo se è firmato con la stessa chiave. La
chiave non sta nel repository e non va pubblicata. Senza quelle variabili la build usa la chiave di
debug locale.

## Licenze dei caratteri

DSEG e Atkinson Hyperlegible sono distribuiti con licenza SIL OFL 1.1, vedi [licenses](licenses).
