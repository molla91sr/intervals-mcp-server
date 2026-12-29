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

I tasti: **Detta pasto** apre la dettatura, **Diario** mostra il dettaglio della giornata,
**Aggiorna** rilegge subito i dati. Un tocco sul display apre il diario.

## Installare

1. Apri il file APK sul telefono e consenti l'installazione da quella fonte.
2. Se un Samsung la blocca, disattiva *Impostazioni > Sicurezza e privacy > Blocco automatico* per il
   tempo dell'installazione, poi riattivalo.
3. Apri **Kcal Watch** e segui le quattro sezioni delle impostazioni.
4. Tocca **Metti il widget nella schermata Home**, oppure tieni premuto sulla Home e scegli
   *Widget > Kcal Watch*. Nasce 4x5 e si ridimensiona.
5. Perché si aggiorni anche a telefono fermo: *Impostazioni > App > Kcal Watch > Batteria > Senza
   restrizioni*.

Serve Android 8 o successivo.

## I tre account

| Account | Cosa serve | Dove |
|---|---|---|
| Intervals.icu | Chiave API | *Impostazioni > Impostazioni sviluppatore* su intervals.icu |
| Strava | ID client e segreto client di una tua applicazione | strava.com/settings/api, con dominio di callback `localhost` |
| Claude | Niente, se sul telefono c'è l'app Claude. In alternativa una chiave API, a consumo | platform.claude.com |

Strava serve anche se Intervals riceve già le sue attività: Intervals non può ripassarle ad altre app
e le consegna vuote. Senza Strava il widget funziona, ma quelle attività restano senza dati.

Strava ha annunciato un nuovo indirizzo per la sua API dal 2027. Se quello attuale smettesse di
funzionare, si cambia nelle impostazioni senza reinstallare l'app. Prima controlla quello ufficiale
nel [changelog di Strava](https://developers.strava.com/docs/changelog/).

## Dettare un pasto

**Senza chiave API** risponde la tua app Claude, con il tuo account:

1. Tocca **Detta pasto** e di' che cosa hai mangiato, distinguendo l'attività dal resto della giornata.
2. Si apre Claude con la richiesta pronta: inviala.
3. Copia la risposta e torna in Kcal Watch, che la legge e la salva da sola. Se non succede, tocca
   **Incolla la risposta**.

Ogni richiesta ha un codice, così una risposta vecchia rimasta negli appunti non viene salvata di
nuovo. Se l'app Claude manca, la richiesta si apre su claude.ai.

**Con una chiave API** il calcolo avviene dentro Kcal Watch, senza passaggi. **Rimuovi la chiave**,
nelle impostazioni, riporta al primo modo.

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

Tutto resta sul telefono, escluso dai backup. Le chiavi sono cifrate con l'Android Keystore. L'app
parla solo con Intervals, Strava e Claude. A Claude arrivano il testo dettato e l'ora, mai le attività
o il profilo. Il riconoscimento vocale è quello del telefono.

Senza chiave API la richiesta resta tra le conversazioni del tuo account Claude. Kcal Watch guarda il
testo copiato solo mentre aspetta una risposta e la sua schermata è aperta.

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
