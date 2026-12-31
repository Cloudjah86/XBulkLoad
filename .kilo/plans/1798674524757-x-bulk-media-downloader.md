# XBulkLoad – Bulk-Download von X-Medien (Android-APK)

## Ziel

Android-App (Kotlin + Jetpack Compose), mit der ein Nutzer nach X-Login alle Bilder und/oder Videos von X-Accounts (inkl. Replies, ohne Retweets) in einen selbst gewählten Ordner herunterladen kann. Pro Lauf ist wählbar: nur Bilder, nur Videos oder beides. Handles werden in einer gespeicherten Liste verwaltet; ein oder mehrere ausgewählte Accounts werden als Batch nacheinander abgearbeitet. Inkrementelle Wiederholungsläufe laden nur neue Medien. CI baut eine Debug-APK.

## Festgelegte Entscheidungen

- **Zugriff:** In-App-WebView-Login auf x.com; `auth_token` + `ct0` werden extrahiert und verschlüsselt gespeichert. Kein X-Developer-Account.
- **Timeline-Zugriff:** Ebenfalls über die eingeloggte X-WebView (`https://x.com/<handle>/media`) per injiziertem JS-Hook auf `fetch`/XHR. Die App liest die `UserMedia`-GraphQL-Antworten mit, statt Query-IDs oder `x-client-transaction-id` selbst zu erzeugen (beides ändert X regelmäßig).
- **Umfang:** Medien aus Original-Posts und Replies (die X-Medientimeline zeigt beides und keine Reposts); Retweets werden zusätzlich über `retweeted_status_result`/Autor-ID gefiltert. Keine Medien aus zitierten Tweets.
- **Medien:** Fotos in Originalauflösung (`?name=orig`), Videos/GIFs als MP4-Variante mit höchster Bitrate.
- **Medienauswahl:** Pro Lauf `Nur Bilder`, `Nur Videos` oder `Beides` (Default). GIFs zählen zu Videos. Nicht gewählte Medien werden nicht heruntergeladen, aber trotzdem als bekannt gespeichert, damit ein späterer Lauf mit anderer Auswahl nichts verpasst.
- **Sensible/18+-Profile:** X-Hinweisseiten werden nicht automatisch weggeklickt. Der Collector pausiert, der Nutzer bestätigt im sichtbaren WebView, danach läuft die Sammlung automatisch weiter. Die App weist auf die X-Einstellung „Sensible Inhalte anzeigen“ hin.
- **Account-Verwaltung & Batch:** Gespeicherte Handle-Liste (mehrere Handles eingeben, löschen, per Checkbox auswählen, alle/keine). Start für einen oder mehrere ausgewählte Accounts als Batch: Der Collector arbeitet die Accounts nacheinander in derselben WebView ab. Fehler eines Accounts (unbekannt, geschützt, leer) stoppen den Batch nicht; nur eine abgelaufene Session beendet ihn. Kein paralleles Sammeln.
- **Vordergrund:** Das Sammeln läuft nur bei geöffneter App, weil die WebView aktiv sein muss; der Collector-Screen hält den Bildschirm mit `FLAG_KEEP_SCREEN_ON` wach und weist darauf hin. Wechselt die App in den Hintergrund oder drückt der Nutzer „Zurück“, pausiert der Batch (`PAUSED`) und wird beim Zurückkehren fortgesetzt; Downloads laufen im Hintergrund weiter.
- **Speicher:** Vom Nutzer gewählter Ordner via SAF (`OpenDocumentTree`, persistierte URI-Berechtigung), Unterordner pro Account.
- **Wiederholungslauf:** Inkrementell (bekannte Tweet-/Medien-IDs überspringen), Schalter „Alles neu suchen“.
- **Build (verbindlich):** Die APK wird ausschließlich in GitHub Actions gebaut (`.github/workflows/android.yml`) und als Artefakt `xbulkload-debug-apk` bereitgestellt. Kein lokaler APK-Build, kein Play-Store/Signing.
- **App-Icon:** Das vorhandene Logo `Images/a_Erstelle_mir_Logo_fü.png` wird per Skript in Launcher-Icons (Legacy-Mipmaps + Adaptive Icon) konvertiert und als App-Icon verwendet.
- **Sprache:** Deutsche UI.

## App-Icon

Quelle: `Images/a_Erstelle_mir_Logo_fü.png` (452×452 px, RGBA; blaues abgerundetes Quadrat mit X und Download-Pfeilen). Quelldatei unverändert lassen.

Konvertierung in der Implementierung (einmalig, Pillow installieren mit `python3 -m pip install --user pillow`):

- Idempotentes Skript `tools/generate_icons.py` (Pillow) anlegen und ausführen. Es erzeugt:
  - **Legacy-Mipmaps:** `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png` mit 48/72/96/144/192 px (Quelle mit LANCZOS herunterskalieren, Transparenz erhalten).
  - **Round-Icons:** `ic_launcher_round.png` je Dichte, Quelle in Kreis maskieren und mit passendem Blau hinterlegen (Fallback für Launcher ohne Adaptive Icons).
  - **Adaptive Icon (API 26+, minSdk ist 26):** `mipmap-anydpi-v26/ic_launcher.xml` und `ic_launcher_round.xml`, bestehend aus `@color/ic_launcher_background` (aus dem Logo gesampelter Blauton, ca. `#0E7FC4`, in `values/colors.xml`) und `@mipmap/ic_launcher_foreground`. Foreground als 432×432-PNG (xxxhdpi): Quelle auf ca. 66–70 % skalieren und zentrieren, sodass das X in der 66-dp-Safe-Zone bleibt; Rest transparent. Ergebnis mit Kreis-, Squircle- und Rounded-Square-Maske prüfen und Skalierung bei Bedarf leicht anpassen.
  - **Optional In-App-Logo:** `drawable-nodpi/ic_logo.png` (256×256) für Login-/Header-Screens.
- Manifest: `android:icon="@mipmap/ic_launcher"`, `android:roundIcon="@mipmap/ic_launcher_round"`, Label `XBulkLoad`.
- Generierte PNGs/XMLs werden eingecheckt; Build und CI benötigen Pillow nicht. Skript im README kurz dokumentieren.

## Architektur

Ein App-Modul, Paket `io.github.cloudjah86.xbulkload`.

- **UI:** Compose + Material 3, Navigation Compose, ViewModel + StateFlow, Room-Flows.
- **Netzwerk:** OkHttp für CDN-Downloads; kein eigener Zugriff auf X-GraphQL.
- **Persistenz:** Room (Medien-Queue, Läufe), DataStore/SharedPreferences für Einstellungen; Cookies AES-GCM-verschlüsselt mit Keystore-Key.
- **Hintergrund:** WorkManager `CoroutineWorker` (foreground, Typ `dataSync`) für Downloads.

### Datenfluss

1. **Login:** WebView öffnet x.com; sobald Cookies `auth_token` und `ct0` vorhanden sind und die Startseite lädt, werden sie aus `CookieManager` gelesen, verschlüsselt gespeichert und die WebView geleert. Beim Öffnen des Collectors werden gespeicherte Cookies in den WebView-CookieStore zurückgeschrieben, falls sie dort fehlen.
2. **Batch starten:** Der Nutzer wählt in der gespeicherten Handle-Liste einen oder mehrere Accounts und startet den Batch. `BatchEntity`/`BatchAccountEntity` speichern Reihenfolge, Auswahl, Medienauswahl und Status pro Account. Der Collector arbeitet die Accounts nacheinander in derselben sichtbaren WebView ab und zeigt „Account 3/15“.
3. **Sammeln pro Account:** Für jeden Account öffnet der Collector `https://x.com/<handle>/media`. Die Collector-WebView lädt ausschließlich x.com/twitter.com; Navigation auf andere Hosts wird abgebrochen (Links extern öffnen), und das JS-Interface ist nur in diesem WebView aktiv. Per `WebViewCompat.addDocumentStartJavaScript` wird `window.fetch`/`XMLHttpRequest` umhüllt; Antworten auf URLs mit `/i/api/graphql/<id>/UserMedia` werden per `@JavascriptInterface` (JSON-String) an Kotlin gemeldet. Der Auto-Scroll startet erst, wenn die erste `UserMedia`-Antwort eintrifft. Solange keine Antwort vorliegt (z. B. Hinweisseite bei sensiblen Profilen, Login-Redirect), bleibt der Collector im Zustand „Warten auf Bestätigung“; der Nutzer kann die sichtbare WebView bedienen, und die App springt automatisch an, sobald die Timeline lädt. Nach Abschluss (oder Fehler) wird der Account-Status gesetzt und der nächste Account geladen.
4. **Parsen:** Pro Antwort `data.user.result.rest_id` (Ziel-User-ID) und Timeline-Instructions auslesen; Pfad `data.user.result.timeline.timeline` (Fallback `timeline_v2`), Einträge aus `TimelineAddEntries` und `TimelineReplaceEntry`. Pro Eintrag `itemContent.tweet_results.result` lesen, `TweetWithVisibilityResults` (`.tweet`) entpacken. Tweets verwerfen, wenn `legacy.retweeted_status_result` gesetzt ist oder die Autor-ID nicht der Ziel-ID entspricht. Aus `legacy.extended_entities.media` (Fallback `entities.media`) Medien extrahieren:
   - `photo` → `media_url_https` mit `?name=orig`, Endung aus URL-Pfad (Default `jpg`).
   - `video`/`animated_gif` → MP4-Variante aus `video_info.variants` mit maximaler `bitrate` (GIF: einzige MP4-Variante). Gibt es keine MP4-Variante, wird das Medium mit Fehlermeldung übersprungen statt den Lauf abzubrechen.
   Alle erkannten Medien werden unabhängig von der Medienauswahl gespeichert; die Auswahl steuert nur, welche Typen heruntergeladen werden.
5. **Paginieren:** JS scrollt alle ~2 s ans Seitenende (`window.scrollBy`, Fallback letztes Timeline-Element `scrollIntoView`). Kommt nach 3 Scrolls (~6–10 s) keine neue `UserMedia`-Antwort mit unbekannten Tweets, ist der Account fertig; der Button „Weiter scrollen“ setzt die Sammlung manuell fort. Inkrementell: Stopp, sobald eine komplette Seite nur bereits bekannte Tweet-IDs enthält (außer „Alles neu suchen“).
6. **Queue:** Alle neuen Medien werden mit Status `pending` in Room eingefügt (Unique-Index auf Account+Tweet-ID+Medienindex), unabhängig von der Medienauswahl. Der Download-Worker wird nach dem ersten gesammelten Account gestartet und lädt parallel zur weiteren Sammlung; die Queue ist accountübergreifend. Bei jedem Einfügen neuer Medien wird die Unique Work mit `APPEND_OR_REPLACE` erneut angestoßen, und der Worker läuft, bis keine passenden `pending`-Einträge mehr existieren – so werden auch während des laufenden Batches nachrückende Medien erfasst.
7. **Download:** Unique Work „downloads“ lädt `pending` Medien, deren `kind` zur Auswahl passt: `PHOTO` bei „Nur Bilder“, `VIDEO`/`GIF` bei „Nur Videos“, alle bei „Beides“. Die Auswahl wird als Input-Data an den Worker übergeben. Nicht passende Einträge bleiben `pending` und werden bei einem späteren Lauf mit passender Auswahl heruntergeladen. Max. 3 parallele Requests. Dateiname `{tweetId}_{index}.{ext}` im Account-Unterordner. Vor dem Schreiben Temp-Dateiname, nach Erfolg umbenennen; vorhandene Zieldatei ⇒ als `done` markieren. Fehler ⇒ `failed` mit Meldung, Retry mit Backoff (max. 3), 429 mit `Retry-After` respektieren. CDN-Requests mit Browser-User-Agent und `Referer: https://x.com/`; bei 403 einmalig mit Session-Cookies wiederholen.
8. **Abschluss:** WorkManager-Notification mit Fortschritt; Room-Flows aktualisieren UI. Abgebrochene `inProgress`-Einträge werden beim Worker-Start auf `pending` zurückgesetzt.

### Datenmodell (Room)

- `MediaEntity`: `id`, `accountHandle`, `tweetId`, `mediaIndex`, `kind` (PHOTO/VIDEO/GIF), `sourceUrl`, `extension`, `state` (PENDING/IN_PROGRESS/DONE/FAILED/SKIPPED), `savedUri`, `error`, `discoveredAt`. Unique `(accountHandle, tweetId, mediaIndex)`.
- `RunEntity`: `id`, `batchId` (nullable), `accountHandle`, `startedAt`, `finishedAt`, `status`, `discovered`, `downloaded`, `failed`, `fullRescan`, `mediaSelection` (IMAGES/VIDEOS/BOTH).
- `AccountEntity`: `handle` (normalisiert ohne `@`, Unique), `addedAt`, `selectedForBatch`, `position`, `lastRunAt`, `lastStatus`, `lastError`. Handle-Liste wird aus dieser Tabelle gespeist; User-ID wird bei Bedarf beim Sammeln ermittelt.
- `BatchEntity`: `id`, `startedAt`, `finishedAt`, `status` (RUNNING/PAUSED/COMPLETED/CANCELLED/SESSION_EXPIRED), `mediaSelection`, `fullRescan`.
- `BatchAccountEntity`: `batchId`, `handle`, `position`, `status` (PENDING/RUNNING/DONE/FAILED/SKIPPED), `error`. Erlaubt Pausieren/Fortsetzen nach Prozess-Tod: PENDING-Accounts werden beim nächsten Start erneut aufgenommen.

### UI-Screens

1. **Login:** Erklärung + WebView; danach „Angemeldet als …“; Logout löscht Cookies, WebStorage und verschlüsselte Session.
2. **Accounts:** Gespeicherte Handle-Liste mit Checkboxen (Alle/Keine), Status des letzten Laufs und Fehlermeldung. Handles hinzufügen (mehrzeiliges Einfügen möglich; Normalisierung: führendes `@` und URLs wie `https://x.com/name` akzeptieren, Duplikate ablehnen), löschen (Medien-/Verlaufsdaten optional mitlöschen). Button „Batch starten (n ausgewählt)“; pro Eintrag auch Einzelstart.
3. **Batch-Optionen:** Anzahl ausgewählter Accounts, Medienauswahl als Segmented Control (`Nur Bilder` | `Nur Videos` | `Beides`, Default `Beides`), Ordnerauswahl (SAF), Optionen („Nur WLAN“, „Alles neu suchen“), Button „Batch starten“; Hinweis auf X-ToS/Urheberrecht.
4. **Sammeln:** sichtbare WebView + Batch-Fortschritt („Account 3/15: @handle“, „Seite X, Y Medien gefunden“), Liste der Account-Status, Abbrechen, „Weiter scrollen“; Hinweis „App geöffnet lassen“ und Bildschirm bleibt an; Wartezustand mit Hinweis, wenn eine X-Hinweisseite bestätigt werden muss; Fehler werden am Account vermerkt, danach geht es automatisch mit dem nächsten weiter.
5. **Downloads:** Fortschritt für die gewählte Medienart (gefunden/heruntergeladen/übersprungen/fehlgeschlagen), Liste fehlgeschlagener Einträge mit „Erneut versuchen“, Abbrechen; läuft auch im Hintergrund weiter.
6. **Verlauf:** letzte Batches/Läufe pro Account; **Einstellungen:** Logout, WLAN-Pflicht, über XBulkLoad/Disclaimer.

## Wichtige Randfälle

- **Session abgelaufen:** Keine neuen `UserMedia`-Antworten/Redirect auf Login ⇒ Batch stoppen, verbleibende Accounts als `SKIPPED` markieren, Hinweis „Bitte erneut anmelden“; nach Login fortsetzbar.
- **Geschützter Account / leere Timeline:** Kommt eine gültige `UserMedia`-Antwort mit leerer Timeline, gilt der Account als `DONE` (0 Medien, Hinweis „keine sichtbaren Medien“). Fehlt jede Antwort (Login-Redirect oder geschützt ohne Follow), wird er `FAILED` mit entsprechendem Hinweis; der Batch läuft weiter.
- **Sensible/18+-Hinweisseite:** Kein Auto-Klick. Der Collector zeigt „Warten auf Bestätigung – bitte im Fenster bestätigen“ und scrollt erst nach der ersten Timeline-Antwort. Bleibt die Timeline nach Bestätigung leer, wird der Account `FAILED` mit Hinweis auf die X-Einstellung „Sensible Inhalte anzeigen“.
- **Ungültiges/unbekanntes Handle:** Normalisierung schlägt fehl oder X liefert keine Timeline-Antwort ⇒ Account `FAILED` mit Fehlermeldung, Batch läuft mit dem nächsten Account weiter.
- **Rate-Limit/Blockade:** Scroll-Intervall erhöhen. Hält das Limit an, Batch pausieren (Status `PAUSED`, verbleibende Accounts `PENDING`) und später fortsetzen; Downloads laufen unabhängig weiter.
- **Batch-Abbruch:** Stoppt die Sammlung nach dem aktuellen Account; verbleibende Accounts werden `SKIPPED`. Bereits in der Download-Queue befindliche Medien werden weiter geladen, bis der Nutzer auch die Downloads abbricht.
- **Prozess-Tod mitten im Batch:** Beim nächsten Öffnen zeigt die App den unterbrochenen Batch mit „Fortsetzen“; der laufende Account startet von oben (inkrementell) neu, `PENDING`-Accounts folgen danach.
- **App-Wechsel/Zurück:** Der Collector pausiert die Scroll-Schleife in `onStop` und setzt sie in `onStart` fort; der Batch-Status bleibt `PAUSED`, bis der Nutzer zurückkehrt. Bereits geladene Medien und die Download-Queue bleiben unberührt.
- **Zielordner nicht mehr verfügbar:** Ist die persistierte SAF-Berechtigung entzogen oder der Ordner gelöscht, markiert der Worker betroffene Medien als `FAILED` („Zielordner nicht verfügbar“); die UI fordert zur erneuten Ordnerauswahl auf. Der Batch kann pausiert und nach Auswahl fortgesetzt werden.
- **X-DOM/API-Änderung:** Parser und JS-Hook zentral kapseln; bei fehlenden Antworten klare Diagnose („Keine Timeline-Antworten erkannt“) statt stillem Fehlschlag.
- **Android 13+:** `POST_NOTIFICATIONS` zur Laufzeit anfragen; Android 15 begrenzt `dataSync`-Foreground-Dienste auf 6 h/24 h – Rest bleibt in der Queue und wird beim nächsten Lauf fortgesetzt.
- **Große Accounts:** Medien seitenweise in die DB schreiben, nicht alles im Speicher halten; SAF-Schreibvorgänge sequenziell pro Datei.
- **Abbruch/Prozess-Tod:** Bereits geladene Medien bleiben `done`; Collector startet neu von oben und überspringt Bekanntes.
- **Auswahlwechsel:** Die inkrementelle Erkennung basiert auf allen gespeicherten Medien, nicht nur auf heruntergeladenen. Medien des zuvor nicht gewählten Typs bleiben `pending` und werden beim nächsten Lauf mit passender Auswahl nachgeladen, ohne die Timeline erneut komplett scannen zu müssen.

## Umsetzungsreihenfolge

1. **Gradle-Projekt:** `settings.gradle.kts`, Root-Build, `gradle/libs.versions.toml`, Wrapper, `app`-Modul, Manifest, Theme, MainActivity mit Navigation. Vorschlag: AGP 9.4.1, Kotlin 2.5.0 (Compose-Plugin gleich), Gradle 9.8.1, compileSdk/targetSdk 37, minSdk 26, JDK 17, Compose BOM 2026.12.00, Room + KSP, WorkManager, OkHttp, kotlinx.serialization, AndroidX WebKit, DocumentFile. Bei Versionskonflikten die offizielle Kompatibilitätsmatrix prüfen.
2. **App-Icon:** `tools/generate_icons.py` mit Pillow anlegen und ausführen; Legacy-Mipmaps, Round-Icons, Adaptive-Icon-XMLs/Foreground und Hintergrundfarbe erzeugen; im Manifest verdrahten. Prüfen, dass die Quelldatei unverändert bleibt.
3. **CI-Build (verbindlich):** `.github/workflows/android.yml` mit Triggern `push`, `pull_request` und `workflow_dispatch`; JDK 17, `android-actions/setup-android@v3` inkl. Installation der benötigten SDK-Plattform (compileSdk 37) und Build-Tools, Gradle-Setup, `./gradlew testDebugUnitTest lintDebug assembleDebug` sowie Upload von `app/build/outputs/apk/debug/app-debug.apk` über `actions/upload-artifact@v4` als `xbulkload-debug-apk`. Die Implementierung baut die APK nicht lokal, sondern stößt den Workflow an (Push oder `workflow_dispatch`) und prüft Lauf und Artefakt.
4. **Datenschicht:** Room-Entities/DAOs (Accounts, Batches, BatchAccounts, Medien, Läufe), Preferences, `SecureCookieStore` (Keystore AES-GCM, `allowBackup=false`, Backup-Regeln).
5. **Login:** Login-Screen, WebView, Cookie-Erkennung/Validierung, Logout, Session-Status.
6. **Parser + Collector:** JS-Bridge, Timeline-Parser mit Fixtures, Retweet-/Autor-Filter, Medien-/Varianten-Auswahl, Speichern aller Medien unabhängig von der Auswahl, inkrementelle Stopp-Logik, Auto-Scroll erst nach erstem `UserMedia`-Response, Warte-Zustand für Hinweisseiten, Collector-Screen.
7. **Batch-Engine:** Batch-Queue mit Reihenfolge und Status pro Account, sequenzieller Account-Wechsel in derselben WebView, Fehler-Isolation, Session-Stopp, Resume nach Prozess-Tod.
8. **SAF + Download:** Ordnerpicker mit persistierter Berechtigung, Account-Unterordner, Dateibenennung/Temp-Datei/Rename, `DownloadWorker` mit Queue, Medienfilter (Bilder/Videos/Beides), Concurrency, Retry, Notification, WLAN-Constraint, Retry-Button.
9. **UI-Vervollständigung:** Account-Liste mit Checkboxen/Hinzufügen/Löschen/Status, Batch-Optionen mit Medienauswahl, Batch-Fortschritt, Verlauf/Einstellungen, Fehlermeldungen, Berechtigungsdialog.
10. **Doku:** README (Installation, APK-Download aus Actions, Bedienung, Icon-Skript, ToS-/Rechte-Hinweis, bekannte Grenzen). Passende Fixture-Tests ergänzen.

## Validierung

- Unit-Tests (`./gradlew testDebugUnitTest`): Parser für Fotos/Videos/GIFs/Replies/Retweets/Quotes, Entpacken von `TweetWithVisibilityResults`, Cursor-/Seiten-Ende-Erkennung, Auswahl der höchsten Video-Bitrate, Dateinamen, inkrementelle Stopp-Logik, Medienfilter (Bilder lädt keine Videos, Videos lädt keine Fotos, GIF zählt zu Videos, späterer Beides-Lauf lädt verbliebene `pending`-Medien), Handle-Normalisierung/Duplikatprüfung, Batch-Reihenfolge/Fehler-Isolation/Resume, leere Timeline (`DONE`) vs. fehlende Antwort (`FAILED`).
- Build, Tests und Lint laufen im GitHub-Actions-Workflow; Nachweis sind ein grüner CI-Lauf und das herunterladbare, debug-signierte Artefakt `xbulkload-debug-apk`, das direkt installierbar ist. Lokal wird keine APK gebaut.
- Icon-Prüfung: erzeugte Dateien haben die erwarteten Maße/Pixel (48–192 px Legacy, 432×432 Foreground); `aapt2 dump badging` (oder `unzip`/Manifest-Prüfung) zeigt `ic_launcher` und `ic_launcher_round`; Adaptive Icon auf Kreis-/Squircle-Maske ohne abgeschnittene Logo-Elemente.
- Manuell auf Gerät/Emulator: Handles hinzufügen/löschen/auswählen; Batch mit mehreren Accounts inkl. eines ungültigen/leeren Accounts (läuft weiter); Login → Sammeln → Download in SAF-Ordner; je Auswahl nur Bilder, nur Videos oder beides; Fotos in Originalgröße, Videos abspielbar; Retweets fehlen; zweiter Lauf lädt nur Neues; Wechsel der Auswahl lädt fehlende Medienart nach; Abbruch/Fortsetzen funktioniert; Logout/Re-Login; großer Account über mehrere Seiten; sensibles Profil mit manueller Bestätigung im WebView.

## Risiken & Hinweise

- Inoffizieller Zugriff über die Web-Session kann gegen X-ToS verstoßen und zu Rate-Limits/Sperren führen. Nur eigene Inhalte oder Inhalte mit Erlaubnis laden; Disclaimer in App und README, kein Umgehen von Zugriffsbeschränkungen.
- WebView-Automatisierung (Scrollen) kann durch X-Änderungen oder Bot-Erkennung brechen; der Collector bleibt sichtbar und abbrechbar. Der Login per Google/Apple funktioniert in eingebetteten WebViews möglicherweise nicht; die App sollte auf X-Benutzername/Passwort hinweisen.
- SAF-Provider können Umbenennen nicht unterstützen; Fallback: direkt schreiben und bei Fehler löschen.
- Netzwerk-/Speicherplatzmangel: Fehler pro Medium speichern, nicht den gesamten Lauf abbrechen.

## Out of Scope

Offizielle X-API, Zugriff auf Accounts ohne Berechtigung, Retweet-Medien, Likes/Bookmarks/DMs, Posten, iOS, lokaler APK-Build, Play-Store-Release/signierte APK, paralleles Sammeln mehrerer Accounts (Batch läuft sequenziell), geplante automatische Läufe.
