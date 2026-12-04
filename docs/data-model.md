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

## Essential

Feste Favoriten-Kachel oben in der Sidebar (Phase 2). Öffnet beim Antippen einen eigenen Tab,
der aber nicht in der Tab-Liste erscheint.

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
