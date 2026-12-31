# RossTube

App Android personale (prima si chiamava "Iscrizioni"; l'identificativo `io.github.surrejeje2020.iscrizioni` e i nomi interni restano quelli).

App Android personale per YouTube: le iscrizioni in ordine cronologico, senza Shorts, con suggerimenti di canali nuovi generati da Claude.
Uso personale: un solo utente, un solo telefono, APK installato a mano e aggiornato dal tasto "Aggiorna" dell'app.

## Stato

| Fase | Stato |
|---|---|
| 1. Scheletro e aggiornamento in-app | completata e verificata (build 1 e 2) |
| 2. Impostazioni e chiavi | completata e verificata (build 3–5) |
| 3. Iscrizioni (senza login, vedi Decisioni) | completata e verificata (build 6–8) |
| 4. Feed senza Shorts | completata e verificata (build 9–10) |
| 5. Cache locale, sincronizzazione e "visto" | completata e verificata (build 11–13) |
| 6. Schermata Canali | completata e verificata (build 14–16) |
| 7. Novità in stile podcast | completata e verificata (build 17–19) |
| 8. Esperimento player incorporato | completata e verificata (build 20–22) |
| 9. Sincronizzazione in background e rifinitura | completata e verificata (build 23–24) |
| 10. Suggerimenti I: Claude | completata e verificata (build 25: idee giudicate buone, circa $0,11 a generazione con Opus) |
| 11. Suggerimenti II: verifica e schede | completata e verificata (build 26) |
| 12. Suggerimenti automatici e chiusura | completata e verificata (build 27; l'utente conferma di avere la copia del keystore) |
| 13. Dopo la specifica: iscriversi e disiscriversi dall'app | completata (build 28: accesso Google; build 29: pulsanti Iscriviti e Disiscriviti; build 30: Disiscriviti anche con pressione lunga nell'elenco Canali) |
| 14. Dopo la specifica: Guarda dopo, canali dormienti, gruppi | completata (build 31: Guarda dopo; build 32: canali dormienti; build 33: gruppi di canali) |
| 15. Dopo la specifica: ascolto la sera | completata (build 34: Ascolta in YouTube Music e modalità sera) |
| 16. Dopo la specifica: app in inglese e restyle Ubuntu | build 35 verificata (inglese, tema Yaru chiaro/scuro, font Ubuntu Sans, icone, icona "Night play"); build 36: layout del mock-up; build 37: live e apertura nell'app YouTube; build 38: nome RossTube |
| 18. Dopo la specifica: History e ripresa | build 39: History, Watched e punto di ripresa (verificata); build 40: capitoli e descrizione nel player; build 41: Not interested e statistiche; build 42: notifiche dei nuovi video; build 43: le liste restano dove eri; build 44: video solo per membri |

## Decisioni prese

- **Telefono:** Android 16 (API 36). `minSdk` 34, `targetSdk` 36.
- **compileSdk 37.2:** lo richiedono le versioni recenti di Compose e AndroidX. Non cambia nulla sul telefono.
- **Stack:** Kotlin, Jetpack Compose, Material 3 con colori dinamici, tema chiaro o scuro di sistema.
- **applicationId:** `io.github.surrejeje2020.iscrizioni`. Non va mai cambiato.
- **Build:** GitHub Actions (il computer dell'utente non ha JDK e Android SDK).
- **Aggiornamenti:** l'app legge `releases/latest` di questo repository. Il versionCode è nel nome dell'APK (`iscrizioni-vc<N>.apk`). L'installazione passa dal `PackageInstaller` di sistema, che chiede una conferma.
- **Chiavi API:** cifrate con AES-GCM e una chiave dell'Android Keystore, salvate con DataStore. Backup automatico di Android disattivato.
- **Prova delle chiavi:** YouTube con channels.list su un canale noto (1 unità); Anthropic con una richiesta Messages da pochi token.
- **Niente login Google (Fase 3):** le iscrizioni stanno sull'account brand del canale, e l'autorizzazione di Android vede solo l'account personale, senza canale. Si leggono quindi con la sola chiave API: `subscriptions.list` con `channelId`, che richiede iscrizioni pubbliche (youtube.com/account_privacy). Così non c'è neanche il problema dei token OAuth che scadono dopo 7 giorni. Il client OAuth Android creato in Google Cloud non è usato.
- **Shorts (Fase 4):** la Home legge la playlist `UULF` + suffisso dell'ID canale, che contiene solo i video lunghi. Verificato con "Verifica Shorts" (confronto con la playlist degli Shorts `UUSH`): nessuno Short trovato, quindi il filtro per durata non serve.
- **Quota:** ogni chiamata dell'app costa 1 unità. Il conteggio stimato è in Impostazioni → Diagnostica.
- **Cache e sincronizzazione (Fase 5):** Room con canali e video. L'elenco delle iscrizioni si rilegge al massimo una volta al giorno; i dettagli dei video solo per quelli nuovi. Misurato: primo aggiornamento 116 unità, successivi 112 (circa 110 canali). Il controllo delle novità costa comunque 1 unità per canale: il risparmio è piccolo, ma la quota basta (circa 85 aggiornamenti al giorno). L'utente ha scelto di non usare i feed RSS.
- **Stato "visto":** colonna `watched` (migrazione Room 1→2). La sincronizzazione inserisce solo video nuovi (`OnConflictStrategy.IGNORE`) per non azzerarlo.
- **Aggiornamento automatico.** WorkManager ogni 4 ore di default (2, 4, 8, 12 o spento), solo con rete e batteria non scarica, senza notifiche. L'esito dell'ultimo giro si vede in Impostazioni.
- **Log degli errori.** Al massimo 200 righe in un file dell'app (errori.log): sincronizzazioni fallite, pagine dei canali, "Aggiorna" e crash. Prima di scrivere ogni riga, l'app toglie tutto ciò che somiglia a una chiave. Si copia da Impostazioni > Diagnostica.
- **Suggerimenti (Fase 10).** "Genera suggerimenti" rilegge le iscrizioni con le descrizioni (circa 3 unità di quota), aggiunge 3 titoli recenti per canale presi dal database e chiede a Claude circa 15 canali, metà simili e metà fuori dalla bolla. La risposta è un JSON vincolato da uno schema (`output_config.format`), con effort `high` e i fallback lato server sui modelli che li supportano. Il modello si sceglie in Impostazioni (predefinito `claude-opus-5-5`). Ogni generazione, riuscita o fallita, è salvata in Room con modello, token e costo stimato. Le chiamate usano HTTP diretto, come la prova della chiave: l'SDK Java di Anthropic su Android avrebbe appesantito molto l'APK.
- **Verifica dei suggerimenti (Fase 11).** Per ogni proposta: prima l'ID del canale o l'@handle (1 unità); se non basta, search.list (100 unità), con un tetto di 1.600 unità per generazione. Vengono scartati i canali non trovati, quelli già seguiti, quelli già scartati e i doppioni. Una scheda sparisce da sola quando l'utente si iscrive al canale o lo scarta; gli scartati si possono ripristinare. Prima di ogni generazione a mano compare una conferma che ricorda il costo (scelta dell'utente).
- **Suggerimenti automatici (Fase 12).** Una volta al mese invece che ogni 15 giorni (scelta dell'utente). Un controllo giornaliero di WorkManager, solo con Wi-Fi e batteria non scarica, genera i suggerimenti se l'ultima generazione riuscita ha almeno 30 giorni; se ci sono schede nuove arriva una notifica discreta, e toccandola si apre la scheda Suggerimenti. Si spegne in Impostazioni > Suggerimenti, dove c'è anche "Prova adesso la generazione automatica". Il prompt elenca i canali già proposti e quelli scartati, così Claude non li ripete.
- **Accesso Google per iscriversi (dopo la specifica).** Lettura sempre con la chiave API; per iscriversi e disiscriversi serve OAuth con scope `youtube`. L'accesso di Android della Fase 3 non vedeva l'account brand, quindi qui si usa il flusso OAuth per app installate nella pagina di Google (scheda di Chrome), con PKCE e il client OAuth Android con "schema URI personalizzato" attivo (redirect `io.github.surrejeje2020.iscrizioni:/oauth2redirect`). L'ID client lo inserisce l'utente nell'app; il refresh token è cifrato come le chiavi. L'app OAuth va messa "In produzione" (non verificata, uso personale), altrimenti i token scadono dopo 7 giorni. Per pubblicarla Google chiede home page e informativa privacy: sono in `docs/`, servite da GitHub Pages (https://surrejeje2020.github.io/youtube/), con dominio autorizzato `surrejeje2020.github.io`.
- **Iscriviti / Disiscriviti (build 29).** "Iscriviti" sulle schede dei suggerimenti (subscriptions.insert, 50 unità); "Disiscriviti" con conferma nella pagina del canale o con una pressione lunga nell'elenco Canali (build 30) (subscriptions.list mine=true, 1 unità, poi delete, 50 unità). Funzionano solo se l'accesso Google è sullo stesso canale delle iscrizioni. Dopo la modifica il database sul telefono si aggiorna subito: il canale nuovo entra con i suoi video (quelli di oltre due settimane già visti), quello lasciato sparisce con i suoi video.
- **Guarda dopo (build 31).** La pressione lunga su un video apre un menu (visto / non visto, Guarda dopo) in Home, Novità e pagina del canale. In Home il filtro "Guarda dopo" mostra la lista, dall'ultimo aggiunto. È indipendente da "visto": un video esce dalla lista quando lo si apre dall'app o con "Togli da Guarda dopo". Colonna `watchLaterAt` nella tabella videos (database versione 6).
- **Canali dormienti (build 32).** In Canali il filtro "Dormienti" mostra i canali senza video lunghi da più di 6 mesi (o senza video lunghi), con il numero sul filtro; si combina con ricerca e ordinamenti. La data è quella dell'ultimo video lungo già letto a ogni aggiornamento, quindi nessuna quota in più.
- **Gruppi di canali (build 33).** In Canali la pressione lunga apre un menu (Gruppi…, Disiscriviti). Da "Gruppi…" si creano, si spuntano e si eliminano i gruppi; un canale può stare in più gruppi e i nomi dei suoi gruppi compaiono sotto il titolo. In Home e Novità una fila di filtri mostra solo i video dei canali di un gruppo; in Novità "segna tutto come visto" vale allora solo per quel gruppo. I gruppi restano sul telefono (tabelle `channel_groups` e `channel_group_members`, database versione 7) e non vanno su YouTube.
- **Schermo bloccato (build 34).** Il player ufficiale incorporato si ferma quando il telefono si blocca, anche con YouTube Premium: l'ascolto in background è una funzione di Premium delle sole app di Google, e le regole di YouTube vogliono il player visibile. Niente trucchi per aggirarlo. Al suo posto: "Ascolta in YouTube Music" (nel menu dei video e nel player) apre il video nell'app YouTube Music, dove con Premium continua a schermo bloccato senza la home di YouTube; e la "modalità sera" nel player (luminosità al minimo, velo scuro, tocchi bloccati, doppio tocco per uscire). Con il player aperto lo schermo resta acceso.
- **Inglese e tema Ubuntu (build 35).** Tutti i testi dell'interfaccia sono in inglese (date con `Locale.ENGLISH`); anche il prompt a Claude e i motivi dei suggerimenti sono in inglese, e i suggerimenti vecchi salvati in italiano vengono ancora riconosciuti. Il nome dell'app resta "Iscrizioni" e l'`applicationId` non cambia. Il tema segue il telefono (chiaro o scuro) con i colori Yaru di Ubuntu 26.04 (arancione #E95420, melanzana #77216F) al posto dei colori dinamici del sistema. Il font è Ubuntu Sans (e Ubuntu Sans Mono), incluso nell'app come font variabile in `res/font`, sotto la Ubuntu Font Licence (copia in `licenses/UBUNTU-FONT-LICENCE.txt`). Le icone della barra in basso sono disegnate a mano (`ui/TabIcons.kt`) come nel mock-up. Nuova icona dell'app "Night play": luna arancione con il play ritagliato su fondo #242424, valida anche come icona a tema.
- **Layout del mock-up (build 36).** Pezzi comuni in `ui/Style.kt`: intestazione con eyebrow in Ubuntu Sans Mono e titolo grande, pulsanti tondi, filtri a pillola (melanzana quando scelti), etichette in mono. Home è una timeline: l'ultimo video in grande con il pallino arancione, poi gli altri per giorno in righe con la miniatura a sinistra; Latest, Watch later e gruppi stanno in una sola fila. New ha le intestazioni dei giorni grandi, il pulsante "All seen" e i filtri dei canali con il numero (si tocca di nuovo per toglierlo); lo swipe mostra una fascia melanzana. Channels ha la ricerca a pillola e il numero dei non visti in mono. Il player in verticale mostra "NOW PLAYING", titolo e canale (passati all'apertura) e due pulsanti grandi a pillola; in orizzontale resta a tutto schermo. Discover, Settings e la pagina del canale usano la stessa intestazione.
- **Live e YouTube Music (build 37).** YouTube tiene le dirette concluse in una playlist a parte ("UULV"), quindi canali come Parabellum sembravano fermi o dormienti. Ora per ogni canale si leggono UULF e UULV e si uniscono: 2 unità per canale invece di 1 (circa 220 unità per aggiornamento con 110 canali). Restano escluse le live programmate e le prime non iniziate. Alcuni video YouTube Music non li riproduce ("Song unavailable", per esempio La Miniera): l'app non può saperlo prima, quindi nel menu dei video e nel player c'è "Open in YouTube app", che con Premium continua anch'essa a schermo bloccato.
- **Nome RossTube (build 38).** Su richiesta dell'utente l'app si chiama RossTube (icona, titolo, Diagnostica, pagine in `docs/`). Non cambiano `applicationId`, namespace, database, tag e nome dell'APK (`iscrizioni-vcN.apk`, che l'aggiornamento interno cerca), così l'app si aggiorna sopra quella installata senza perdere dati né l'accesso Google. Il nome sulla schermata di consenso Google si cambia a mano nella console (Branding).
- **History e ripresa (build 39).** Aprire un video non lo rende più "visto": esce da New ed entra in **History** (colonna `openedAt`); diventa **Watched** (`finishedAt`) solo oltre il 90%, a fine video o con "Mark as watched". Il player dell'app comunica la posizione ogni 3 secondi con un'interfaccia JavaScript che riceve solo numeri, e la salva (`positionSeconds`) ogni 15 secondi, in pausa e alla chiusura; alla riapertura riparte 5 secondi prima, con "Start over". I video aperti in YouTube Music, nell'app YouTube o in Chrome entrano in History senza posizione. In Home ci sono le pillole History (raggruppata per giorno di apertura, con "Clear history") e Watched (per giorno di fine). Sulle miniature una barra arancione mostra quanto si è visto. Database versione 8.
- **Capitoli e descrizione (build 40).** All'apertura il player scarica la descrizione del video (videos.list, 1 unità). Se contiene almeno tre tempi a partire da 0:00, in ordine crescente (le regole dei capitoli di YouTube), mostra l'elenco dei capitoli: un tocco salta lì, e quello in corso è evidenziato. Sotto c'è la descrizione, chiusa su 4 righe con "Show more" e link toccabili. La parte sotto il video ora scorre.
- **Not interested e statistiche (build 41).** "Not interested" nel menu dei video (colonna `hiddenAt`, database versione 9) toglie il video da Home, New, Watch later, History e pagina del canale; in Settings > Hidden videos si rimettono tutti con "Restore all". Le statistiche (icona in alto in Channels) si calcolano da History e Watched, quindi contano solo dalla build 39: tempo guardato nelle ultime 8 settimane (durata dei video finiti più il punto raggiunto in quelli in corso, una stima), video finiti questa settimana, canali più guardati negli ultimi 30 giorni e canali che hanno pubblicato almeno 2 video in 90 giorni senza che tu ne abbia aperto uno.
- **Notifiche dei nuovi video (build 42).** Campanella per canale (colonne `bell` e `bellSince`, database versione 10), dalla pagina del canale o dalla pressione lunga in Channels; filtro "Bell" in Channels. YouTube non manda notifiche push a un'app senza server, quindi controlla RossTube: dopo ogni aggiornamento automatico e con un controllo rapido dei soli canali con la campanella (WorkManager, 30 min / 1 h / 2 h / spento; 2 unità per canale). Si notificano solo i video usciti dopo l'accensione della campanella, non visti e non nascosti, una volta sola (`notifiedAt`); una notifica per video con miniatura, riunite sotto un riepilogo. Tocco: player dell'app (il video entra in History). Pulsanti: "YouTube Music" e "Watch later". Ore di silenzio 23–7: i video trovati di notte si notificano al primo controllo dopo le 7. In Settings > Notifications: interruttore, frequenza, ore di silenzio e "Send test notification".
- **Posizione nelle liste (build 43).** Tornando da un canale, dalle statistiche o da un'altra scheda, la lista restava in cima perché veniva smontata e perdeva il suo stato. Ora ogni scheda tiene il suo stato (`rememberSaveableStateHolder` in AppRoot) e le liste hanno uno stato salvato creato prima dei dati, uno per filtro: cambiando filtro, modalità o ordinamento si riparte dall'inizio, tornando indietro si resta dove si era.
- **Video solo per membri (build 44).** Le playlist UULF e UULV non li contengono. Per i canali segnati "I'm a member" (stella nella pagina del canale o pressione lunga in Channels; colonna `member`, database versione 11) si legge anche la playlist `UUMO` + suffisso dell'ID canale, 1 unità in più per canale. Non è documentata da Google: se YouTube la rifiuta l'aggiornamento continua e l'errore va nel registro ("Members videos"). Quella playlist contiene anche gli Shorts per membri, quindi lì si scartano i video fino a 3 minuti. I video sono segnati `membersOnly`, hanno l'etichetta MEMBERS e si aprono nell'app YouTube, anche dalla notifica: il player incorporato non ha l'accesso all'account e quindi all'abbonamento. Le API ufficiali non dicono di quali canali si è membri, per questo l'interruttore è manuale.
- **CI (dopo la build 42).** I passi del workflow mandano l'output in `tee`; senza pipefail una compilazione fallita risultava riuscita (successo con la build 42, per un errore 429 di Maven Central: niente APK né release). Ora il job usa `shell: bash`, che su GitHub Actions attiva `-eo pipefail`. Se capita un errore temporaneo si rilancia il run.
- **Riproduzione (esito della Fase 8).** Tre scelte in Impostazioni > Riproduzione, tutte con il player ufficiale: "Dentro l'app" (predefinita, scelta dell'utente), "Scheda di Chrome" e "App YouTube". L'utente vuole evitare di rientrare nell'app YouTube, dove ritrova Shorts e suggerimenti.
  - Build 20: nella WebView YouTube chiedeva "Sign in to confirm you're not a bot". La causa erano i cookie di terze parti, spenti di default nelle WebView; dalla build 21 sono accesi, e il player non può più uscire verso altre pagine.
  - Build 21: entrambe le prove funzionano. La scheda di Chrome usa la pagina /embed con l'accesso già fatto in Chrome.
  - Checklist: "Dentro l'app" mette in pausa il video quando l'app va in background, perché i player incorporati non possono riprodurre in background. Pubblicità, qualità e schermo spento non sono state riportate in dettaglio: l'utente ha detto "sembra funzioni tutto".
- **Repository pubblico:** non contiene segreti. Le chiavi API staranno solo nelle impostazioni dell'app.
- **Novità.** Mostra tutti i video non visti, raggruppati per giorno. "Segna tutto come visto" li segna come visti e ricorda il momento: i video vecchi che arrivano dopo aprendo la pagina di un canale (usciti prima di quel momento) entrano già visti, così Novità mostra solo i video davvero nuovi e il numero coincide con quello di Canali.

## Come si compila

Serve JDK 17 e l'Android SDK con `platforms;android-37.2` e `build-tools;37.0.0`.

```bash
./gradlew assembleDebug
```

Per una build firmata servono le variabili d'ambiente `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` e `KEY_PASSWORD`. Senza di esse la build di release non è firmata.

## Come si rilascia

```bash
scripts/release.sh fase-01-build-2 0.1.1 "Cosa è cambiato in questa build"
```

Lo script incrementa `versionCode` in `version.properties` e fa un commit intitolato `Release <tag> (…)` con le note, poi fa push del branch.
Il workflow `.github/workflows/android.yml` riconosce il titolo, costruisce l'APK firmato e crea tag e release.
Il tag lo crea GitHub Actions perché dall'ambiente cloud di Claude Code i tag non si possono pubblicare.

Ogni altro push su un branch lancia solo una build di controllo (debug).

## Firma e keystore

Il keystore si crea una volta sola e si riusa sempre: con una firma diversa Android rifiuta l'aggiornamento.
Keystore e password non stanno nel repository. Il workflow li legge da due segreti di GitHub Actions:

- `KEYSTORE_BASE64`: il file del keystore codificato in base64.
- `KEYSTORE_PASSWORD`: la password (vale sia per il keystore sia per la chiave, alias `iscrizioni`).

**Backup obbligatorio:** se il keystore va perso, l'app installata non si può più aggiornare. Bisogna disinstallarla e perdere i dati locali.

## Ripartire con un telefono nuovo

1. Sul telefono nuovo apri la pagina delle release del repository (https://github.com/surrejeje2020/youtube/releases), scarica l'APK dell'ultima release (`iscrizioni-vcN.apk`) e installalo. Android chiede di consentire l'installazione dal browser: è normale.
2. Apri l'app. In Impostazioni:
   - **Il tuo canale:** scrivi l'@handle del canale con le iscrizioni (l'account brand) e salva. Le iscrizioni devono essere pubbliche (youtube.com/account_privacy).
   - **Chiavi API:** incolla la chiave YouTube Data API e quella Anthropic, poi premi Prova su ciascuna. Le chiavi stanno solo sul telefono, cifrate: vanno reinserite su ogni telefono nuovo. Se non le hai più, si rigenerano in Google Cloud Console (credenziali del progetto) e su console.anthropic.com.
3. Torna in Home e trascina verso il basso: l'app rilegge iscrizioni e video.
4. Al primo Aggiorna, concedi il permesso "installa app sconosciute"; quando l'app lo chiede, concedi anche le notifiche, che servono solo ai suggerimenti automatici.

Lo stato "visto", gli scartati e la cronologia dei suggerimenti stanno solo sul vecchio telefono e non si trasferiscono (il backup dei dati è tra le estensioni possibili).

L'APK funziona sul telefono nuovo, e si aggiorna da lì in avanti, solo perché è firmato sempre con lo stesso keystore: per questo il backup del keystore (vedi sopra) è obbligatorio.
