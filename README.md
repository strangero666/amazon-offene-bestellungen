# Offene Bestellungen – Android-App für Amazon Seller

Zeigt alle offenen Amazon-Bestellungen (nicht versandt, teilweise versandt, optional ausstehend) mit den wichtigsten Infos:

- Bestellnummer, Bestelldatum, Status, Marktplatz, Gesamtbetrag
- **Versand spätestens bis** (überfällige und heute fällige Bestellungen werden farbig markiert)
- Artikel mit Titel, SKU, ASIN, Menge, Einzelpreis, Summe, Geschenknachricht
- Käufername und Lieferadresse (wenn deine App die Rolle dafür hat, siehe unten)
- **Stornierungsanfragen des Käufers**: rot markiert, mit Grund, immer ganz oben, eigener Filter „Stornoanfragen“
- Suche, Filter (Alle / Stornoanfragen / Überfällig / Heute fällig), Nummer/Adresse kopieren, Bestellung direkt im Seller Central öffnen
- **Käufernachrichten** lesen und beantworten (über dein E-Mail-Postfach, siehe Abschnitt 3), mit Zuordnung zur Bestellung
- Demo-Modus mit Beispieldaten, um die App ohne Zugangsdaten anzuschauen

Die App nutzt die neue **Orders API v2026-01-01** der Selling Partner API (SP-API). Die alte Version (v0) stellt Amazon bis 27.03.2027 ab.

---

## 1. App installieren

1. Auf dem Handy dieses Repository auf GitHub öffnen (angemeldet), rechts auf **Releases** tippen.
2. Beim neuesten Build die Datei **OffeneBestellungen.apk** herunterladen.
3. Datei öffnen. Android fragt einmalig, ob der Browser „Apps aus unbekannten Quellen“ installieren darf → erlauben.
4. Installieren und öffnen. Zum Ausprobieren in den Einstellungen den **Demo-Modus** einschalten.

Jede Änderung am Code baut automatisch eine neue APK (Reiter **Actions** → „APK bauen“).

## 2. Zugangsdaten bei Amazon erstellen (einmalig, ca. 10 Minuten)

Du brauchst drei Werte: **Client-ID**, **Client-Secret** und **Refresh-Token**. Alles passiert im Seller Central, angemeldet mit dem Hauptkonto (Administrator).

### a) App anlegen
1. Seller Central → **Apps und Dienste** → **Apps entwickeln** (Developer Central).
2. **Neuen App-Client hinzufügen**.
3. Name z. B. „Offene Bestellungen Handy“, API-Typ **SP-API**.
4. Rollen: **Bestandsaufnahme und Auftragsverfolgung** (Inventory and Order Tracking) anhaken.
   Für Käufername und Lieferadresse zusätzlich **Versand an Endkunden (eingeschränkt)** / *Direct-to-Consumer Shipping (Restricted)*.
   Ist diese Rolle ausgegraut, musst du sie erst im Entwicklerprofil beantragen (Developer Central → Entwicklerprofil bearbeiten → Rolle hinzufügen). Amazon prüft das, meist einige Tage. Ohne diese Rolle funktioniert die App trotzdem, nur ohne Adressen.
5. Speichern.

### b) Client-ID und Client-Secret
In der App-Liste bei deiner App unter **LWA-Anmeldedaten** auf **Anzeigen** klicken. Dort stehen:
- **Client-Kennung** (beginnt mit `amzn1.application-oa2-client.`) → *Client-ID*
- **Client-Geheimnis** → *Client-Secret*

### c) Refresh-Token (Selbstautorisierung)
1. In der App-Liste beim Pfeil neben **App bearbeiten** auf **Autorisieren** klicken.
2. **Autorisieren** bestätigen. Amazon zeigt das **Aktualisierungstoken** (beginnt mit `Atzr|`) → *Refresh-Token*.
3. Dieses Token gilt dauerhaft (bis du die Autorisierung widerrufst). Wenn du später eine Rolle hinzufügst, musst du einmal neu autorisieren und das neue Token eintragen.

### d) In die App eintragen
Handy-App → **Einstellungen** (Zahnrad):
- Client-ID, Client-Secret, Refresh-Token einfügen
- Region **Europa**, Marktplatz **Deutschland** (weitere nach Bedarf)
- **Speichern & laden**

Die Werte werden verschlüsselt nur auf dem Handy gespeichert (Android Keystore) und nur an Amazon gesendet. Bitte nicht per Chat, Mail o. Ä. weitergeben.

## 3. Käufernachrichten einrichten

Amazon bietet keine Schnittstelle, um Käufernachrichten per App zu lesen. Amazon schickt aber jede Käufernachricht als E-Mail an die Adresse, die im Seller Central für Nachrichten hinterlegt ist. Die App liest diese E-Mails (IMAP) und sendet Antworten per E-Mail (SMTP) an die anonyme Amazon-Adresse des Käufers (…@marketplace.amazon.de). Amazon stellt die Antwort dann im Nachrichtenverlauf zu.

1. **Seller Central → Einstellungen → Benachrichtigungen**: prüfen, an welche Adresse Käufernachrichten gehen.
2. **Genehmigte Absender**: Die Adresse, von der die App antwortet, muss im Seller Central als genehmigter Absender eingetragen sein (Einstellungen → Benachrichtigungen → Nachrichten / „Genehmigte Absender“ bzw. „Zulässige E-Mail-Adressen“). Sonst verwirft Amazon die Antwort.
3. **Passwort fürs Postfach**:
   - Gmail: App-Passwort anlegen (Google-Konto → Sicherheit → Bestätigung in zwei Schritten muss an sein → App-Passwörter). Das normale Gmail-Passwort funktioniert nicht.
   - GMX / WEB.DE: im Web-Postfach unter Einstellungen → POP3/IMAP-Abruf den Zugriff erlauben.
   - T-Online: eigenes E-Mail-Passwort aus dem Kundencenter.
   - Outlook/Hotmail funktioniert nicht, weil Microsoft dort nur noch eine spezielle Anmeldung (OAuth) erlaubt.
4. In der App unter **Einstellungen → Käufernachrichten** Anbieter wählen, E-Mail-Adresse und Passwort eintragen, speichern.
5. Oben in der Liste über das ✉-Symbol öffnest du alle Nachrichten. Bestellungen mit Nachricht tragen ein ✉-Kennzeichen, in der Detailansicht siehst du die Nachrichten und kannst antworten.

Hinweise: Antworten nur auf Nachrichten, die der Käufer geschickt hat. Keine Links, Werbung oder eigene Kontaktdaten senden (Amazon-Richtlinien). Als „beantwortet“ markiert die App nur Antworten, die aus der App gesendet wurden.

## 4. Gut zu wissen

- **Abrufgrenze:** Amazon erlaubt für die Bestellsuche nur wenige Abrufe (kurz hintereinander ca. 20, danach etwa einer alle 3 Minuten). Die App merkt sich den letzten Stand und lädt beim Öffnen nur neu, wenn er älter als 5 Minuten ist. Neu laden: nach unten ziehen oder ↻ tippen.
- **Zeitraum:** Standardmäßig werden Bestellungen der letzten 30 Tage durchsucht (einstellbar bis 90).
- **FBA:** Standardmäßig nur selbst versendete Bestellungen (FBM). Abschaltbar in den Einstellungen.
- **Stornierungsanfragen:** kommen aus dem Feld `cancellation.cancellationRequest` der Bestellpositionen. Bitte solche Bestellungen nicht versenden, sondern im Seller Central bearbeiten (Knopf „Im Seller Central öffnen“).
- **Fehler „Anmeldung fehlgeschlagen / invalid_grant“:** Refresh-Token oder Client-Secret falsch, oder das Client-Secret wurde bei Amazon erneuert (das passiert regelmäßig, Amazon kündigt es per Mail an) → neue Werte eintragen.
- **Fehler 403:** Die App hat die Rolle „Bestandsaufnahme und Auftragsverfolgung“ nicht, oder die Region passt nicht zum Marktplatz.

## Technik

- Kotlin, Jetpack Compose (Material 3), minSdk 26 (Android 8)
- OkHttp + kotlinx.serialization, keine AWS-Signatur nötig (nur LWA-Token im Header `x-amz-access-token`)
- Endpunkte: `POST https://api.amazon.com/auth/o2/token`, `GET /orders/2026-01-01/orders`, `GET /orders/2026-01-01/orders/{orderId}`
- Tests: `./gradlew testDebugUnitTest`, APK: `./gradlew assembleRelease`
- Selbst bauen: Projekt in Android Studio öffnen → Build → Build APK
