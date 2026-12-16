# Iscrizioni

App Android personale per YouTube: le iscrizioni in ordine cronologico, senza Shorts, con suggerimenti di canali nuovi generati da Claude.
Uso personale: un solo utente, un solo telefono, APK installato a mano e aggiornato dal tasto "Aggiorna" dell'app.

## Stato

| Fase | Stato |
|---|---|
| 1. Scheletro e aggiornamento in-app | completata e verificata (build 1 e 2) |
| 2. Impostazioni e chiavi | completata e verificata (build 3–5) |
| 3. Iscrizioni (senza login, vedi Decisioni) | completata e verificata (build 6–8) |
| 4. Feed senza Shorts | da fare |
| 5–12 | da fare |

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
- **Repository pubblico:** non contiene segreti. Le chiavi API staranno solo nelle impostazioni dell'app.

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

1. Scarica l'APK dell'ultima release da GitHub e installalo.
2. Concedi il permesso "installa app sconosciute" quando l'app lo chiede, al primo Aggiorna.
