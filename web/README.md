# Offene Bestellungen – Website

Die Website ersetzt die Android-App: offene Amazon-Bestellungen (SP-API Orders v2026-01-01), Stornoanfragen,
Käufernachrichten per E-Mail, Plentymarkets (Storno, DHL-Adresskorrektur, Status je Bestellung, Lieferaufträge),
Artikelliste mit „max. Stück pro Paket“ – jetzt mit Anmeldung und Benutzerverwaltung.

## Was die Website kann

- **Anmeldung** mit Benutzername und Passwort. Rollen:
  - **Administrator**: alles, zusätzlich Einstellungen (Zugangsdaten), Benutzer und Protokoll.
  - **Mitarbeiter**: Bestellungen, Nachrichten, Artikel, alle Aktionen – sieht aber nie Zugangsdaten.
- Neue Benutzer bekommen ein Startpasswort und müssen es bei der ersten Anmeldung ändern.
- Nach 5 falschen Passwörtern wird das Konto 15 Minuten gesperrt; Sitzungen laufen nach 12 Stunden Inaktivität ab.
- **Protokoll**: wer wann storniert, eine Adresse korrigiert, aufgeteilt, geantwortet oder Einstellungen geändert hat.
- Alle gespeicherten Daten (Zugangsdaten, Bestellungen mit Adressen, Benutzer) liegen **verschlüsselt** (AES-256-GCM)
  im Docker-Volume. Der Schlüssel liegt daneben in `secret.key` (oder in `APP_SECRET_KEY`).
- Daten werden automatisch alle 10 Minuten aktualisiert (einstellbar) und von allen Benutzern gemeinsam genutzt.

## Installation zuhause (Docker Desktop)

1. **Docker Desktop** installieren und starten (https://www.docker.com/products/docker-desktop/).
2. Auf GitHub im Repository `amazon-offene-bestellungen` auf **Code → Download ZIP** klicken und entpacken.
3. Im entpackten Ordner in den Unterordner **`web`** wechseln. Dort eine Datei **`.env`** anlegen mit:
   ```
   ADMIN_PASSWORD=ein-sicheres-startpasswort
   ```
   (Ohne diese Datei wird ein Passwort erzeugt und im Log angezeigt: `docker compose logs`.)
4. Im Ordner `web` ein Terminal öffnen (Windows: im Explorer in die Adresszeile `cmd` tippen) und starten:
   ```
   docker compose up -d --build
   ```
   Der erste Start dauert einige Minuten.
5. Im Browser **http://localhost:8080** öffnen, mit `admin` und dem Startpasswort anmelden und ein eigenes Passwort festlegen.
6. Unter **Einstellungen** die Zugangsdaten eintragen (Amazon LWA, Plentymarkets, Postfach) – oder erst den Demo-Modus testen.
7. Unter **Benutzer** Konten für Mitarbeiter anlegen.

Im Heimnetz ist die Seite von anderen Geräten über `http://<Name-oder-IP-des-PCs>:8080` erreichbar
(Windows fragt beim ersten Start evtl., ob Docker im privaten Netzwerk freigegeben werden soll).
Die Website läuft nur, solange der PC an ist.

## Zugriff von unterwegs (empfohlen: Tailscale)

Bitte **keine Portfreigabe** im Router einrichten. Stattdessen:

1. Tailscale (kostenlos) auf dem PC und auf Handy/Laptop installieren, überall mit demselben Konto anmelden.
2. Dann ist die Seite von überall unter `http://<PC-Name>:8080` erreichbar – nur für deine eigenen Geräte.
3. Optional HTTPS: auf dem PC `tailscale serve --bg 8080` ausführen, dann ist sie unter `https://<PC-Name>.<tailnet>.ts.net`
   erreichbar. In diesem Fall in `.env` ergänzen und neu starten:
   ```
   COOKIE_SECURE=true
   TRUST_PROXY=true
   ```
   (Mit `COOKIE_SECURE=true` funktioniert die Anmeldung nur noch über https://.)

Mitarbeiter, die von außerhalb zugreifen sollen, lädst du in dein Tailnet ein (oder teilst den PC mit ihnen).

## Aktualisieren

Neue Version als ZIP herunterladen, entpacken, die `.env` hinüberkopieren und im Ordner `web` erneut
`docker compose up -d --build` ausführen. Die Daten bleiben im Volume erhalten.

## Datensicherung

Die Daten liegen im Docker-Volume `web_daten` (enthält auch den Schlüssel `secret.key` – ohne ihn sind die Daten nicht lesbar).
Sichern (im Ordner `web`):
```
docker run --rm -v web_daten:/data -v "%cd%":/backup alpine tar czf /backup/sicherung.tgz -C /data .
```
(unter macOS/Linux `"$PWD"` statt `"%cd%"`). Die Sicherungsdatei enthält Zugangsdaten – sicher aufbewahren.

## Passwort vergessen

Ein anderer Administrator kann unter **Benutzer → Passwort zurücksetzen** ein neues Startpasswort erzeugen.
Gibt es keinen anderen Administrator: Container stoppen, im Volume `users.bin` löschen und mit `ADMIN_PASSWORD` neu starten
(alle Benutzer müssen dann neu angelegt werden, Einstellungen und Daten bleiben).

## Entwicklung

```
../gradlew -p web test          # Tests
../gradlew -p web run           # startet lokal auf http://localhost:8080 (Daten im Ordner web/data)
```
Der Code für Amazon, Plentymarkets und Mail (`src/main/kotlin/com/sellerorders/app/…`) stammt aus der Android-App,
die Website selbst liegt in `src/main/kotlin/com/sellerorders/web/`.
