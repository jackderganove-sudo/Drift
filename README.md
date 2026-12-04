# Drift

Ein ruhiger, minimalistischer Browser für Android im Stil von Zen Browser und Helium – auf Basis
von Mozillas **GeckoView**. Später auch für iPad und Linux. Projektvision und Architektur: [CLAUDE.md](CLAUDE.md),
Datenmodell: [docs/data-model.md](docs/data-model.md).

## Phase 1 (aktueller Stand)

- Tabs öffnen/schließen/wechseln, Zurück/Vor/Neu laden, Ladefortschritt
- Adressleiste unten (Wischen links/rechts = Tab wechseln, nach oben = Tab-Übersicht)
- URL- oder Suche-Erkennung, Standardsuche DuckDuckGo (änderbar)
- Offline-!bangs (`!g !w !yt !gh !r !a !maps !dd` + ~35 weitere, eigene in den Einstellungen)
- uBlock Origin wird beim ersten Start automatisch installiert
- Downloads, Vollbild-Videos, Datei-Upload (inkl. Kamera), Website-Berechtigungen, Kontextmenü
- Sitzung bleibt nach Neustart erhalten, Export als JSON

## APK herunterladen

GitHub → **Actions** → letzter grüner Lauf „Android“ → Artifact `Drift-0.1.x-arm64-v8a` (für den Pixel).
Das Artifact ist eine ZIP-Datei mit der APK.

## Signierung (GitHub-Secrets)

Die Release-APK wird in GitHub Actions mit einem eigenen Schlüssel signiert. Android akzeptiert
Updates nur, wenn sie mit **demselben** Schlüssel signiert sind – den Keystore also gut aufheben.

1. Keystore einmalig erzeugen (lokal, nicht im Repo):

   ```bash
   keytool -genkeypair -v -storetype PKCS12 -keystore drift-release.keystore \
     -alias drift -keyalg RSA -keysize 4096 -validity 36500 \
     -dname "CN=Drift, O=jackderganove, C=DE"
   ```

   `keytool` fragt nach einem Passwort (für Store und Schlüssel dasselbe verwenden).

2. Secrets im Repo setzen (GitHub → Settings → Secrets and variables → Actions → *New repository secret*)
   oder per `gh`:

   ```bash
   base64 -w0 drift-release.keystore | gh secret set KEYSTORE_BASE64 --repo jackderganove-sudo/Drift
   gh secret set STORE_PASSWORD --repo jackderganove-sudo/Drift   # fragt das Passwort ab
   gh secret set KEY_PASSWORD   --repo jackderganove-sudo/Drift   # dasselbe Passwort
   gh secret set KEY_ALIAS      --repo jackderganove-sudo/Drift --body drift
   ```

3. Fertig – jeder Push baut eine signierte APK.

Lokal signiert bauen: `DRIFT_KEYSTORE=/pfad/drift-release.keystore STORE_PASSWORD=… KEY_PASSWORD=… KEY_ALIAS=drift ./gradlew assembleRelease`.
