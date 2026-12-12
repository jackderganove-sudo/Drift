# Drift – Datenmodell (schemaVersion 1)

Dieses Modell ist der gemeinsame Nenner aller Drift-Plattformen (Android, iPad, Linux) und die
Grundlage für späteren Sync. Es beschreibt **was** der Nutzer hat (Spaces, Tabs, Essentials,
Lesezeichen), nicht **wie** eine Engine es intern speichert.

Referenzimplementierung: `app/src/main/java/com/jackderganove/drift/model/Models.kt`.

## Konventionen

| Thema | Regel |
|---|---|
| Format | JSON, UTF-8, Feldnamen in `camelCase` |
| IDs | UUID v4 als String (`"3f6c…"`), auf allen Geräten eindeutig |
| Zeit | Unix-Zeit in **Millisekunden** (UTC) als Zahl |
| Farben | `"#RRGGBB"` |
| Optional | Fehlende optionale Felder = `null`; Leser müssen unbekannte Felder **ignorieren** |
| Reihenfolge | `order` ist eine Zahl (Double), aufsteigend sortiert; Einfügen zwischen zwei Einträgen = Mittelwert, kein Umnummerieren nötig (sync-freundlich) |
| Versionierung | `schemaVersion` im Wurzelobjekt. Felder nur mit Default hinzufügen. Umbenennen/Entfernen nur mit neuer Version + Migration |

## Space

Eine getrennte Tab-Gruppe (z. B. „Privat“, „Arbeit“). Phase 1 kennt nur den Standard-Space.

```json
{ "id": "…", "name": "Standard", "icon": "🌊", "color": "#7AA2F7", "order": 0.0, "createdAt": 1764806400000 }
```

| Feld | Typ | Bedeutung |
|---|---|---|
| `id` | String | UUID |
| `name` | String | Anzeigename |
| `icon` | String | ein Emoji |
| `color` | String | Akzentfarbe des Spaces |
| `order` | Double | Position in der Space-Leiste |
| `createdAt` | Long | Erstellzeit |
| `lastActiveTabId` | String? | Tab, der beim Verlassen des Spaces aktiv war – wird beim Zurückwechseln wieder ausgewählt (seit Phase 2, Default `null`) |

## Tab

```json
{
  "id": "…", "spaceId": "…", "url": "https://example.org/", "title": "Example",
  "faviconUrl": null, "pinned": false, "order": 3.0,
  "createdAt": 1764806400000, "lastActiveAt": 1764810000000,
  "archivedAt": null, "parentId": null
}
```

| Feld | Typ | Bedeutung |
|---|---|---|
| `spaceId` | String | Zu welchem Space der Tab gehört (immer gesetzt) |
| `url`, `title` | String | Zuletzt angezeigte Seite |
| `faviconUrl` | String? | Optional, wird nicht zwingend synchronisiert |
| `pinned` | Boolean | Angeheftet: wird nie automatisch archiviert (Phase 2) |
| `order` | Double | Position innerhalb des Spaces |
| `lastActiveAt` | Long | Zuletzt ausgewählt – Grundlage für Auto-Archiv (Phase 2) |
| `archivedAt` | Long? | `null` = offen; sonst Zeitpunkt der Archivierung |
| `parentId` | String? | Tab, aus dem dieser geöffnet wurde (für „zurück zum Eltern-Tab“) |
| `essentialId` | String? | Gehört der Tab zu einem Essential, steht hier dessen ID: Er erscheint nicht in der Sidebar-Liste und wird nie archiviert (seit Phase 2, Default `null`) |

**Abschnitte in der Sidebar:** angepinnte Tabs (`pinned = true`) oben, darunter „Heute“ (alle übrigen offenen
Tabs), beide nach `order` sortiert. **Auto-Archiv:** nicht angepinnte Tabs ohne `essentialId`, deren
`lastActiveAt` länger zurückliegt als die eingestellte Zeit (1 h / 12 h / 24 h / 7 Tage / nie, Standard 12 h,
gerätelokale Einstellung), bekommen `archivedAt = jetzt`. Der gerade angezeigte Tab wird nie archiviert.
Ein archivierter Tab behält seine `spaceId`, auch wenn der Space gelöscht wurde; beim Wiederherstellen
landet er dann im aktiven Space.

## Essential

Feste Favoriten-Kachel oben in der Sidebar (Phase 2), höchstens **12** pro Space sichtbar
(globale + eigene). Öffnet beim Antippen einen eigenen Tab (`Tab.essentialId` zeigt auf das Essential),
der nicht in der Tab-Liste erscheint; ist er schon offen, wird zu ihm gesprungen.

| Feld | Typ | Bedeutung |
|---|---|---|
| `id`, `url`, `title` | String | |
| `faviconUrl` | String? | |
| `order` | Double | |
| `spaceId` | String? | `null` = in allen Spaces sichtbar |

## Bookmark

Baum aus Ordnern und Links (Lesezeichen sind in Arc/Zen nachrangig, aber nötig für Import/Sync).

| Feld | Typ | Bedeutung |
|---|---|---|
| `id` | String | |
| `parentId` | String? | `null` = Wurzel |
| `type` | `"folder"` \| `"link"` | |
| `title` | String | |
| `url` | String? | nur bei `link` |
| `order` | Double | Position im Ordner |
| `createdAt` | Long | |

## DriftData (Wurzel / Export)

```json
{
  "schemaVersion": 1,
  "exportedAt": 1764810000000,
  "platform": "android",
  "activeSpaceId": "…",
  "selectedTabId": "…",
  "spaces": [ … ], "tabs": [ … ], "essentials": [ … ], "bookmarks": [ … ]
}
```

## Versionen und Import

- Phase 2 hat nur Felder **hinzugefügt** (`Space.lastActiveTabId`, `Tab.essentialId`), darum bleibt `schemaVersion` = 1.
- Import (`parseDriftData`): Exporte mit höherer `schemaVersion` werden abgelehnt (sonst gingen deren Daten
  stillschweigend verloren); ältere werden schrittweise migriert. Danach repariert `normalized()` Verweise
  (mindestens ein Space, gültiger aktiver Space/Tab, offene Tabs nur in existierenden Spaces).
- Import-Modi: **Ersetzen** (alles durch den Export ersetzen) oder **Zusammenführen** (gleiche IDs werden
  durch den Export ersetzt, neue hinzugefügt).
- Referenzimplementierung der Logik: `app/src/main/java/com/jackderganove/drift/model/Workspace.kt` (unit-getestet).

## Was **nicht** ins portable Modell gehört

- Engine-Zustand (Gecko `SessionState`, WKWebView `interactionState`, QtWebEngine-History) –
  Android speichert ihn separat in `engine_state.json` (`{ "<tabId>": "<gecko-state-json>" }`).
- Einstellungen pro Gerät (Theme, Material You) – liegen im DataStore.
- Thumbnails/Screenshots.

## Dateien auf Android

| Datei (in `filesDir`) | Inhalt |
|---|---|
| `drift_data.json` | `DriftData` – wird bei jeder Änderung (gedrosselt) geschrieben |
| `engine_state.json` | Gecko-Verlauf je Tab |

Export: Einstellungen → „Daten als JSON exportieren“ schreibt `DriftData` an einen frei wählbaren Ort.
