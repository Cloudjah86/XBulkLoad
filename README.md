# XBulkLoad

Android-App zum Bulk-Download von X-Medien (Bilder/Videos) über eine in der App eingeloggte X-Web-Session. APK ausschließlich über GitHub Actions.

## Installation

1. GitHub Actions Workflow `Android CI` ausführen (oder Push auf `main`).
2. Artefakt `xbulkload-debug-apk` herunterladen und installieren.

## App-Icon regenerieren

```bash
python3 -m pip install --user pillow
python3 tools/generate_icons.py
```

Quelle: `Images/a_Erstelle_mir_Logo_fü.png` (unverändert lassen).

## Hinweise

- Nur eigene Inhalte oder Inhalte mit Erlaubnis laden. Beachte X-ToS und Urheberrecht.
- Login per X-Benutzername/Passwort (Google-/Apple-SSO funktioniert in eingebetteten WebViews oft nicht).
- Falls die Login-Seite leer bleibt, Android System WebView bzw. Chrome über den Play Store aktualisieren und im Login-Screen „Erneut laden“ nutzen.
- Sensible Inhalte müssen in den X-Einstellungen aktiviert werden; Hinweisseiten werden manuell bestätigt.
