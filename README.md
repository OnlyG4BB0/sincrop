# Sincrop

App **Telefono** per Android con stile Material You, da impostare come app telefono predefinita.
Quando arriva una chiamata mostra tre pulsanti: **Rifiuta**, **Rispondi** e **Sincrop**.

**Sincrop** chiude la chiamata dell'operatore e richiama la persona **via internet**, con una voce
compressa a bassissimo consumo di dati. Durante la chiamata Sincrop si possono anche usare una
**lavagna condivisa**, gli **sticker** presi dalla galleria e la **condivisione dello schermo**.

## Installazione

1. Scarica `Sincrop-x.y.z.apk` dalla pagina [Releases](../../releases/latest).
2. Aprilo sul telefono e consenti l'installazione da questa fonte, se Android lo chiede.
3. Apri Sincrop e accetta di impostarla come **app telefono predefinita**.
4. Tocca ⚙️ nella barra di ricerca e inserisci **il tuo numero di telefono** (serve per Sincrop).

Serve Android 10 o successivo. Per tornare all'app di prima:
Impostazioni → App → App predefinite → App Telefono.

## Funzioni

- Preferiti, Recenti e Contatti. I contatti sono quelli della rubrica del telefono, compresi quelli
  sincronizzati con l'account Google.
- Tastierino con suggerimenti dei contatti.
- Schermata di chiamata con muto, vivavoce, tastierino, attesa e spegnimento dello schermo
  vicino all'orecchio.
- **Sincrop**:
  - voce Opus a 6 kbps mono, in pacchetti da 80 ms: circa 100 KB al minuto, con un contatore dei
    dati realmente usati durante la chiamata;
  - lavagna condivisa con colori e gomma;
  - sticker importati dalla galleria (si spostano trascinando, si ingrandiscono pizzicando, si
    tolgono con un doppio tocco);
  - condivisione dello schermo in H.264 leggero (480 px, circa 10 fotogrammi al secondo).

## Come funziona Sincrop

1. A chiama B normalmente. Durante la chiamata l'app di A si collega al server Sincrop.
2. B preme **Sincrop**: la chiamata normale viene rifiutata e il server invia ad A l'invito.
   Se l'app di A è chiusa, il server la sveglia con una notifica push (Firebase Cloud Messaging).
3. Il telefono di A squilla con "Ti richiama con Sincrop". Se A risponde, la chiamata parte via internet.

**Sincrop deve essere installata su tutti e due i telefoni.**

## Limiti attuali

- Il collegamento al server **non è cifrato** e il numero di telefono **non viene verificato**.
  Non usare Sincrop per conversazioni riservate.
- Le chiamate Sincrop squillano come notifica: con il telefono in silenzioso o in Non disturbare
  potrebbero non suonare. Non funzionano con i tasti delle cuffie Bluetooth né con Android Auto,
  e non compaiono nei Recenti.

## Privacy

Contatti e registro chiamate vengono letti solo sul telefono e non vengono inviati a nessuno.
Durante l'uso di Sincrop il server riceve il tuo numero e quello della persona che chiami, e inoltra
voce, lavagna, sticker e schermo all'altro telefono senza salvarli.

## Struttura del progetto

- [`SincropDialer/`](SincropDialer): app Android (Kotlin, Jetpack Compose).
- [`SincropServer/`](SincropServer): server Node.js che mette in contatto i telefoni e inoltra i dati.

### Compilare l'app

Serve Android Studio (o JDK 17+ e Android SDK 34). In `SincropDialer/local.properties` metti:

```properties
sdk.dir=C\:\\percorso\\Android\\Sdk
sincrop.url=ws://IL_TUO_SERVER/sincrop/ws
sincrop.key=LA_STESSA_CHIAVE_DEL_SERVER
# opzionale, per la build release firmata: file con storeFile, storePassword, keyAlias, keyPassword
sincrop.signing=C:/percorso/sincrop-release.properties
# opzionale, per le notifiche push: valori del google-services.json del tuo progetto Firebase
sincrop.fcm.apiKey=...
sincrop.fcm.appId=...
sincrop.fcm.projectId=...
sincrop.fcm.senderId=...
```

Poi esegui `./gradlew assembleRelease` (oppure `assembleDebug`).

### Avviare il server

```bash
cd SincropServer
npm install --omit=dev
PORT=3090 SINCROP_KEY=una-chiave-a-caso node server.js
```

Per le notifiche push aggiungi `FIREBASE_SA=/percorso/chiave-account-di-servizio.json` (la chiave
privata dell'account di servizio Firebase) e, se vuoi, `TOKENS_FILE=/percorso/tokens.json`.
Senza queste variabili il server funziona lo stesso, ma non sveglia le app chiuse.

Il server ascolta su `127.0.0.1`: mettilo dietro un proxy (es. nginx) che inoltri `/sincrop/` con il
supporto WebSocket. Un esempio è in [`SincropServer/nginx-sincrop.conf`](SincropServer/nginx-sincrop.conf),
e un servizio systemd in [`SincropServer/sincrop.service`](SincropServer/sincrop.service).
La chiave serve solo a tenere lontani i client che non sono Sincrop: essendo dentro l'app, non è segreta.
