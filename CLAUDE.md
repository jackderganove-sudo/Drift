# Drift – Projektkontext für Claude

Drift ist ein eigener Browser im Stil von **Zen Browser** und **Helium** (Arc-inspiriert):
ruhig, minimalistisch, viel Luft, Werkzeuge erst dann sichtbar, wenn man sie braucht.

- Repo: `github.com/jackderganove-sudo/Drift` (öffentlich – wegen freier Actions-Minuten, auch macOS-Runner für die iPad-Version später). Nie Schlüssel, Passwörter oder Tokens committen.
- Builds laufen über **GitHub Actions** (kein Mac vorhanden). Lokal gibt es ein Android-SDK + JDK 21 unter CachyOS, damit kann man auch lokal bauen und testen.
- Zielgerät für Android: **Google Pixel** (arm64-v8a).
- Sprache der App-Oberfläche: Deutsch. Code, Bezeichner und Kommentare: Englisch.

## Plattformen (gleiche Designsprache, je Gerät angepasst)

| Plattform | Technik | Status |
|---|---|---|
| Android | Kotlin + Jetpack Compose, Engine **GeckoView** (stabile Version von `maven.mozilla.org`, nie selbst kompilieren) | Phase 1 |
| iPad | SwiftUI + WKWebView | später |
| Linux | Qt 6 / QML + QtWebEngine | später |

Die Plattformen teilen **Designsprache und Datenmodell**, nicht den Code. Darum ist das Datenmodell
(siehe unten und `docs/data-model.md`) plattformneutral und als JSON exportierbar.

## Designsprache

- Dunkles Theme ist Standard. Farben (Tokyo-Night-artig):
  - Hintergrund `#1A1B26`, Flächen `#24283B`, Akzent `#7AA2F7`, Text `#C0CAF5`
  - Gedämpfter Text `#787C99`, Trennlinien `#2F3549`, Fehler `#F7768E`, Erfolg `#9ECE6A`
- Runde Ecken (Pillen und 20–28 dp Radien), viel Luft, wenige sichtbare Bedienelemente.
- Adressleiste **unten** (Daumenzone), als schwebende Pille. Auf Tablet/Desktop später in die Sidebar.
- Material You (dynamische Farben) nur als optionaler Schalter in den Einstellungen.
- Hell/Dunkel/System als Auswahl; Standard ist Dunkel.

## Fahrplan Version 1

1. **Phase 1 – Grundgerüst** (fertig, siehe unten): Tabs, Navigation, Downloads, Vollbild, Upload,
   Berechtigungen, Adressleiste unten, URL-/Suche-Erkennung, Offline-!bangs, uBlock Origin
   automatisch, Tab-Raster, Theme, Sitzung wiederherstellen, CI mit signierter APK.
2. **Phase 2 – Spaces, Essentials, Auto-Archiv, Sidebar** (umgesetzt, Details unten): Arc/Zen-Sidebar
   statt Tab-Raster, Spaces mit Name/Emoji/Farbe, Essentials (max. 12), Auto-Archiv (Standard 12 h),
   Archiv-Ansicht, JSON-Import.
3. **Phase 3 – Glance, Compact Mode, Befehlspalette, Fire-Tabs**: Glance = Link-Vorschau als
   schwebendes Fenster (langes Drücken). Compact Mode = Leisten blenden sich beim Scrollen aus.
   Befehlspalette = eine Eingabe für Tabs, Befehle, Lesezeichen, Bangs. Fire-Tabs = private
   Wegwerf-Tabs (eigener privater GeckoSession-Kontext), die beim Schließen alles vergessen.

**Später (nach V1):** Boosts (eigenes CSS pro Seite), Live-Folders (RSS/GitHub-Feeds als Ordner),
Claude-KI-Sidebar, Sync zwischen Android/iPad/Linux.

## Architektur Android (Stand Phase 2)

Ein Modul `app`, Paket `com.jackderganove.drift`:

```
model/      Plattformneutrales Datenmodell (kotlinx.serialization): Tab, Space, Essential, Bookmark, DriftData
            Workspace.kt: reine, unit-getestete Logik (Abschnitte, Space-Wechsel, Archiv, Essentials,
            Import/Normalisierung) – iPad/Linux können sie 1:1 nachbauen
search/     Reines Kotlin, unit-getestet: InputResolver (URL vs. Suche), Bangs, SearchEngines
engine/     GeckoView-Anbindung: GeckoRuntime (Singleton), TabSessionManager (Tab-ID → GeckoSession),
            Delegates (Navigation, Progress, Content, Permission, Prompt), ExtensionManager (uBO),
            FaviconStore (Icons direkt von der Seite: apple-touch-icon, sonst favicon.ico; Cache filesDir/favicons)
engine/downloads/  DownloadManager (prozessweiter Singleton, überlebt Activity/ViewModel), DownloadService
            (Vordergrund-Dienst Typ dataSync + Benachrichtigungen), DownloadStorage (MediaStore/FileProvider),
            DownloadModels (Statusmaschine + ProgressTracker, unit-getestet)
data/       SessionStore (JSON-Dateien), SettingsRepository (DataStore)
browser/    BrowserViewModel: einziger Zustand für die UI (StateFlow), alle Aktionen laufen hierüber
ui/         Compose: Theme, BrowserScreen, AddressBar, MenuSheet, Dialoge, Settings, Downloads, Archiv
ui/tabs/    TabOverview-Slot (`TabOverviewState`/`TabActions`, Zusatzfelder mit Defaults),
            Sidebar + CollapsedSidebar, SpaceDialogs. TabGrid (Phase 1) ist noch vorhanden, aber ungenutzt.
```

Regeln:
- Die UI spricht nie direkt mit GeckoSession, sondern nur über `BrowserViewModel` → `TabSessionManager`.
- Gecko-spezifischer Zustand (Verlauf eines Tabs = `GeckoSession.SessionState`) wird **getrennt**
  vom portablen Modell gespeichert (`engine_state.json`), weil WKWebView/QtWebEngine ihn nicht lesen können.
- Neue Tabs bekommen immer eine `spaceId` (Phase 1: der Standard-Space), damit Phase 2 nichts migrieren muss.
- Hintergrund-Tabs nach einem Neustart werden **lazy** geöffnet (erst beim Auswählen), um RAM zu sparen.

### Sidebar, Spaces, Essentials, Archiv (Phase 2)
- **Gesten (Handy):** Der linke Bildschirmrand ist Androids Zurück-Geste – die Sidebar öffnet **nie** per
  Randwisch, sondern per Tipp oder Wisch nach rechts auf dem Tab-Zähler bzw. Wisch nach oben auf der URL-Pille.
  Wisch links/rechts auf der Pille wechselt den **Space** (der Tab-Wechsel per Wisch aus Phase 1 entfällt).
- **Breite ≥ 840 dp** (`LocalConfiguration.screenWidthDp`, entspricht WindowSizeClass „expanded“):
  feste Sidebar links (300 dp), einklappbar auf 56 dp nur mit Icons; Zustand in den Einstellungen.
- Sidebar-Aufbau: Essentials (4 pro Reihe) → Space-Name mit Menü → angepinnt → Trennlinie „Heute“
  (mit „Leeren“) → Space-Punkte + Archiv → „Neuer Tab“.
- Tabs: Tippen = wechseln, seitlich wischen = schließen, langer Druck = Menü (Essentials global/Space,
  Anpinnen, In Space verschieben, Schließen), langer Druck + ziehen = sortieren; über der Trennlinie
  ablegen = anpinnen. Reihenfolge über fraktionale `order`-Werte (Mittelwert), kein Umnummerieren.
- Space-Farbe = Akzentfarbe der App (animiert, `DriftTheme(accentHex)`); mit Material You gewinnt das Hintergrundbild.
  Beim Wechsel erscheint kurz ein Chip „Emoji Name“ über der Adressleiste.
- Jeder Space merkt sich `lastActiveTabId`. Space löschen: Tabs → Archiv, Space-eigene Essentials weg.
- Essential-Tabs (`Tab.essentialId`) stehen nicht in der Liste und werden nie archiviert; Tippen auf
  ein Essential springt zum offenen Tab oder öffnet ihn.
- Auto-Archiv läuft beim Laden der Sitzung und in `MainActivity.onStart` (Rückkehr in die App), kein
  Hintergrunddienst. Archivierte Tabs: GeckoSession wird geschlossen, `engine_state` bleibt für das Wiederherstellen.
- Import: Ersetzen oder Zusammenführen; neuere `schemaVersion` wird abgelehnt.

### Downloads (Stand nach dem Bugfix vor Phase 2)
- Status: läuft → pausiert/fertig/fehlgeschlagen/abgebrochen; pausiert → läuft/abgebrochen;
  fehlgeschlagen/abgebrochen → läuft (erneut versuchen); fertig ist endgültig (`DownloadStatus.canTransitionTo`).
- Kopieren in 64-KiB-Blöcken, Fortschritt höchstens alle 250 ms, Geschwindigkeit über 2-s-Fenster.
- Pause/Erneut versuchen setzen per HTTP-`Range` fort (206 → anhängen, sonst von vorn).
  Reißt Geckos ursprünglicher Antwort-Strom ab, wird einmal automatisch mit neuer Anfrage fortgesetzt.
- Verlauf in `downloads.json` (gerätelokal, **nicht** Teil von DriftData). Nach einem Neustart wird
  „läuft“ zu „fehlgeschlagen – Unterbrochen“.
- Der Vordergrund-Dienst darf nur aus dem Vordergrund (oder per Benachrichtigungs-Aktion) starten
  (Android 12+). Ohne Dienst friert Android den Prozess im Hintergrund nach Sekunden ein → Download bricht ab.
- Tabs, die nur für einen Download geöffnet wurden (leerer Titel, kein Verlauf), werden geschlossen;
  wiederhergestellte Download-Tabs werden still verworfen statt erneut zu fragen.
- Nach App-Update/Prozess-Tod liefert Android den ursprünglichen VIEW-Intent erneut: MainActivity merkt
  sich den zuletzt geöffneten Link (`intents`-SharedPreferences) und ignoriert die Wiederholung.
- Gerätetests ohne Taps: nur in Debug-Builds gibt es `debug/DebugDownloadReceiver`
  (`adb shell am broadcast -f 32 -n com.jackderganove.drift.debug/com.jackderganove.drift.debug.DebugDownloadReceiver --es cmd start --es url <URL>`,
  außerdem `pause|resume|cancel|remove` für den neuesten Download). Für Hintergrund-Tests die Debug-App
  vorübergehend per `cmd deviceidle whitelist +com.jackderganove.drift.debug` freistellen und danach wieder entfernen.

## Datenmodell (Kurzfassung – vollständig in `docs/data-model.md`)

Exportformat `DriftData` (JSON, `schemaVersion` = 1), Zeitstempel = Unix-Millisekunden (UTC), IDs = UUID-Strings:

- **Space** `{id, name, icon, color, order, createdAt}`
- **Tab** `{id, spaceId, url, title, faviconUrl?, pinned, order, createdAt, lastActiveAt, archivedAt?, parentId?}`
- **Essential** `{id, url, title, faviconUrl?, order, spaceId?}` (`spaceId = null` → in allen Spaces)
- **Bookmark** `{id, parentId?, type: "folder"|"link", title, url?, order, createdAt}`
- **DriftData** `{schemaVersion, exportedAt, platform, activeSpaceId, selectedTabId?, spaces, tabs, essentials, bookmarks}`

Änderungen am Modell: Felder nur **hinzufügen** (mit Default), nie umbenennen/entfernen, ohne
`schemaVersion` zu erhöhen und eine Migration zu schreiben. iPad/Linux übernehmen dasselbe JSON.

## Build & CI

- Toolchain: Gradle 9.9.2, AGP 9.5.3, Kotlin 2.4.21, JDK 21, compileSdk 37, minSdk 26.
- GeckoView-Version steht in `gradle/libs.versions.toml` (`geckoview`). Aktualisieren: neueste
  `<release>` aus `https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview/maven-metadata.xml`.
- Release-APK nur für `arm64-v8a` (Pixel); `x86_64` als zweite Split-APK für den Emulator.
- APK-Größe (arm64, gemessen 2026-12-12): ohne R8 214,9 MB → mit R8 199,8 MB (Dex 58,8 → 5,3 MB)
  → zusätzlich komprimierte native Libs (`jniLibs.useLegacyPackaging = true`) **95,0 MB**. Fast alles ist
  GeckoViews `libxul.so`. Preis der Kompression: Android entpackt die Libs bei der Installation (~80 MB mehr Speicher).
- R8: GeckoView bringt eigene Consumer-Regeln mit, kotlinx.serialization ebenso; `proguard-rules.pro`
  hält zusätzlich die Serializer unserer Modellklassen.
- CI-Job `smoke`: startet die R8-Release-APK (x86_64) im Emulator (API 34), öffnet https://example.com
  und wartet auf die Log-Zeile `DriftPage: stop success=true` (`.github/scripts/smoke.sh`).
- `.github/workflows/android.yml`: bei jedem Push Unit-Tests + signierte Release-APKs als Artifact.
  Secrets: `KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
- Der Keystore liegt lokal außerhalb des Repos in `../Drift-keystore/` (nie committen).
- Lokal bauen: `./gradlew testDebugUnitTest assembleDebug` (Debug hat Paket-Suffix `.debug`).

## Arbeitsweise

- Kleine, testbare Schritte, regelmäßig committen.
- Reine Logik (Suche, Bangs, Modell, Serialisierung) bekommt Unit-Tests in `app/src/test`.
- Auf dem Pixel testen (Skill `pixel-adb`), bevor etwas als fertig gilt. Emil verfolgt Sessions oft per
  Remote Control **auf demselben Pixel**: vor jedem UI-Tap prüfen, dass Drift im Vordergrund ist
  (`dumpsys activity activities | grep topResumedActivity`), sonst landet der Tap in einer anderen App.
  Testdateien danach löschen, Debug-App deinstallieren.
