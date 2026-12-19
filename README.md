# PDF Reader

Lettore PDF leggero per Android 8.0+ (minSdk 26), Kotlin + Jetpack Compose.
Usa il `PdfRenderer` integrato in Android: nessuna libreria PDF esterna, APK release ≈ 1,3 MB.

## Funzioni
- Apertura dal selettore di file, da «Apri con» (file manager, browser, email) e da «Condividi» verso l'app
- Pagine in colonna con scorrimento continuo; indicatore «pagina / totale»: toccandolo si apre «Vai alla pagina»
- Zoom con due dita (1×–5×) e doppio tocco (1× ↔ 2,5×); a zoom finito le pagine vengono ridisegnate ad alta risoluzione
- **Ricerca** nel testo: risultati evidenziati sulle pagine, contatore «3 / 12», frecce per scorrere i risultati (anche a pagina ingrandita); parte dalla pagina che stai leggendo
- **Salva copia**: il selettore di sistema permette di scegliere cartella e nome del file
- **Condividi**: foglio di condivisione di Android (email, Drive, Quick Share, stampa...)
- Mantiene documento, pagina e zoom dopo la rotazione o la chiusura dell'app da parte del sistema

## Limiti (PdfRenderer)
- I PDF protetti da password non si aprono (messaggio d'errore)
- La ricerca usa le API di testo di PdfRenderer: Android 15+, oppure Android 12–14 con gli aggiornamenti di sistema di Google Play (estensione SDK 13). Sui dispositivi più vecchi il tasto Cerca mostra un avviso
- Non trova testo nei PDF scansionati (sono immagini, senza testo)
- Niente selezione/copia del testo

## Struttura
- `pdf/PdfDoc.kt` — apertura, rendering in background, cache LRU delle pagine
- `pdf/RenderMath.kt` — regole di risoluzione (testate in `src/test`)
- `ui/PdfViewer.kt` — lista pagine, gesti di zoom/spostamento
- `ui/ReaderScreen.kt` — barra, stati, dialog, salva/condividi
- `ReaderViewModel.kt` — stato, salvataggio, preparazione condivisione

## Build
```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest
```

## Versione finale (firmata)
```bash
./crea-chiave.sh               # la prima volta chiede la password e crea la chiave; poi compila
```
Produce `PdfReader-1.0.apk`. La chiave è in `~/.android/keys/pdfreader-release.jks`,
la password in `keystore.properties` (escluso da git): conservarne una copia, servono per
gli aggiornamenti. Per una nuova versione aumentare `versionCode` in `app/build.gradle.kts`.

## Autore
Andrea A ([Andrea14-ing](https://github.com/Andrea14-ing))

## Licenza
Copyright (C) 2026 Andrea A.

Questo programma è software libero: puoi ridistribuirlo e/o modificarlo secondo i termini della
**GNU General Public License** pubblicata dalla Free Software Foundation, versione 3 o
(a tua scelta) qualsiasi versione successiva. È distribuito nella speranza che sia utile, ma
SENZA ALCUNA GARANZIA. Il testo completo è nel file [LICENSE](LICENSE).

I file `ui/theme/Color.kt` e `ui/theme/Theme.kt` derivano dal modello di progetto di Android
(© The Android Open Source Project, licenza Apache 2.0, compatibile con la GPL v3) e ne
mantengono l'intestazione.
