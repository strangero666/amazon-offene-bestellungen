package com.sellerorders.web

import com.sellerorders.app.api.Marketplace
import com.sellerorders.app.api.Region
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.mail.MailProvider
import com.sellerorders.app.plenty.formatStatus
import kotlinx.html.*

fun FlowContent.messageCard(v: View, m: BuyerMessage) {
    val answered = v.isAnswered(m)
    a(href = "/nachricht?id=${enc(m.messageId)}", classes = "card message" + if (!answered) " unread" else "") {
        div("row") {
            strong { +(m.buyerName ?: m.replyTo) }
            span("small") { +formatTime(m.receivedEpochMs) }
        }
        div("small bold") { +m.subject }
        div("small ellipsis2") { +m.text }
        div("badges") {
            if (answered) badge("Beantwortet", "green") else badge("Offen", "orange")
            m.orderId?.let { badge(it, "gray") }
        }
    }
}

fun HTML.messagesPage(ctx: Ctx, v: View) = page(ctx, "Nachrichten", "messages", v) {
    div("toolbar") {
        h1 { +"Käufernachrichten (${v.messages.messages.size})" }
        postForm(ctx, "/aktualisieren", classes = "inline") { button(classes = "primary") { if (v.refreshing) disabled = true; +"Aktualisieren" } }
    }
    p("muted") { +"Stand: ${formatTime(v.messages.fetchedAtEpochMs)}" }
    if (!v.messagesEnabled) banner("Das Postfach ist noch nicht eingerichtet (Einstellungen → Käufernachrichten).", "info")
    v.messagesError?.let { banner(it, "error") }
    if (v.messages.messages.isEmpty()) p("empty") { +"Keine Käufernachrichten gefunden." }
    div("cards") { v.messages.messages.sortedByDescending { it.receivedEpochMs }.forEach { messageCard(v, it) } }
}

fun HTML.messagePage(ctx: Ctx, v: View, id: String) = page(ctx, "Nachricht", "messages", v) {
    p { a(href = "/nachrichten") { +"← Alle Nachrichten" } }
    val m = v.messages.messages.firstOrNull { it.messageId == id }
    if (m == null) {
        h1 { +"Nachricht nicht gefunden" }
        return@page
    }
    h1 { +m.subject }
    field("Von", m.buyerName ?: m.replyTo)
    field("Eingegangen", formatTime(m.receivedEpochMs))
    m.orderId?.let { oid -> div("field") { span("label") { +"Bestellung" }; a(href = orderUrl(oid)) { +oid } } }
    section {
        h2 { +"Nachricht" }
        pre("message-text") { +m.text }
        if (m.fullText != m.text) {
            details {
                summary { +"Ganze E-Mail anzeigen" }
                pre("message-text small") { +m.fullText }
            }
        }
    }
    val replies = v.repliesFor(m.messageId)
    if (replies.isNotEmpty()) {
        section {
            h2 { +"Deine Antworten" }
            replies.forEach { r ->
                div("card reply") {
                    div("small muted") { +formatTime(r.sentEpochMs) }
                    pre("message-text") { +r.text }
                }
            }
        }
    }
    section {
        h2 { +"Antworten" }
        if (!v.messagesEnabled) {
            p("small") { +"Zum Antworten muss das Postfach eingerichtet sein." }
        } else {
            postForm(ctx, "/nachricht/antworten", "Antwort an ${m.buyerName ?: "den Käufer"} senden?") {
                hiddenInput(name = "id") { value = m.messageId }
                textArea(rows = "8") { name = "text"; required = true; placeholder = "Deine Antwort an den Käufer …" }
                p("small muted") { +"Die Antwort geht über Amazon an den Käufer. Die Absenderadresse muss im Seller Central freigegeben sein." }
                button(classes = "primary") { +"Antwort senden" }
            }
        }
    }
}

fun HTML.articlesPage(ctx: Ctx, v: View, query: String, onlyMissing: Boolean) = page(ctx, "Artikel", "articles", v) {
    val limits = v.articles.maxPerPackage
    val q = query.trim().lowercase()
    val list = v.articles.articles
        .filter { !onlyMissing || limits[it.variationId] == null }
        .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.number.orEmpty().lowercase().contains(q) }
    val back = "/artikel?q=${enc(query)}" + if (onlyMissing) "&ohne=1" else ""
    div("toolbar") {
        h1 { +"Artikel & Paketgrößen" }
        postForm(ctx, "/artikel/aktualisieren", classes = "inline") { button(classes = "primary") { +"Artikel aus Plenty laden" } }
    }
    p("muted") {
        +"Aktive Artikel mit Bestand. „Max. Stück pro Paket“ wird für den Vorschlag zur Aufteilung in Lieferaufträge genutzt. Stand: ${formatTime(v.articles.fetchedAtEpochMs)}"
    }
    if (!v.plentyEnabled) banner("Plentymarkets ist noch nicht eingerichtet.", "info")
    form(action = "/artikel", method = FormMethod.get, classes = "search") {
        searchInput(name = "q") { value = query; placeholder = "Suche: Name, Artikelnummer" }
        label("check") { checkBoxInput(name = "ohne") { value = "1"; checked = onlyMissing }; +" Nur ohne Paketgröße (${v.articles.articles.count { limits[it.variationId] == null }})" }
        button { +"Filtern" }
    }
    if (list.isEmpty()) p("empty") { +"Keine Artikel gefunden." }
    table("list") {
        thead { tr { th { +"Artikel" }; th { +"Nummer" }; th(classes = "num") { +"Bestand" }; th { +"Max. Stück pro Paket" } } }
        tbody {
            list.forEach { a ->
                tr {
                    td { +a.name }
                    td { +(a.number ?: "–") }
                    td("num") { +a.stockNet.let { if (it == Math.floor(it)) it.toInt().toString() else it.toString() } }
                    td {
                        postForm(ctx, "/artikel/paketgroesse", classes = "inline row-form") {
                            hiddenInput(name = "variationId") { value = a.variationId.toString() }
                            hiddenInput(name = "back") { value = back }
                            numberInput(name = "max") { min = "1"; value = limits[a.variationId]?.toString().orEmpty(); placeholder = "–" }
                            button { +"Speichern" }
                        }
                    }
                }
            }
        }
    }
}

fun HTML.accountPage(ctx: Ctx) = page(ctx, "Mein Konto", "account") {
    h1 { +"Mein Konto" }
    field("Benutzername", ctx.user.username)
    field("Rolle", ctx.user.role.label)
    if (ctx.user.mustChangePassword) banner("Bitte lege jetzt ein eigenes Passwort fest.", "info")
    section {
        h2 { +"Passwort ändern" }
        postForm(ctx, "/konto", classes = "narrow") {
            label { +"Aktuelles Passwort"; passwordInput(name = "current") { required = true; attributes["autocomplete"] = "current-password" } }
            label { +"Neues Passwort (mind. 10 Zeichen)"; passwordInput(name = "new") { required = true; minLength = "10"; attributes["autocomplete"] = "new-password" } }
            label { +"Neues Passwort wiederholen"; passwordInput(name = "repeat") { required = true; minLength = "10"; attributes["autocomplete"] = "new-password" } }
            button(classes = "primary") { +"Passwort ändern" }
        }
        p("small muted") { +"Nach der Änderung werden alle anderen Sitzungen dieses Kontos abgemeldet." }
    }
}

fun HTML.settingsPage(ctx: Ctx, s: StoredSettings) = page(ctx, "Einstellungen", "settings") {
    h1 { +"Einstellungen" }
    p("muted") { +"Zugangsdaten werden verschlüsselt auf dem Server gespeichert und hier nie wieder angezeigt. Leere Passwortfelder behalten den gespeicherten Wert." }
    postForm(ctx, "/einstellungen", classes = "settings") {
        fun FlowContent.text(label: String, name: String, value: String, hint: String? = null) =
            label { +label; textInput(name = name) { this.value = value; attributes["autocomplete"] = "off" }; hint?.let { small { +it } } }
        fun FlowContent.secret(label: String, name: String, stored: Boolean, clearName: String) {
            label {
                +label
                passwordInput(name = name) { placeholder = if (stored) "•••••• gespeichert – leer lassen zum Beibehalten" else "nicht gesetzt"; attributes["autocomplete"] = "new-password" }
            }
            if (stored) label("check") { checkBoxInput(name = clearName); +" gespeicherten Wert löschen" }
        }
        fun FlowContent.check(label: String, name: String, on: Boolean) = label("check") { checkBoxInput(name = name) { checked = on }; +" $label" }
        fun FlowContent.number(label: String, name: String, value: String) = label { +label; textInput(name = name) { this.value = value; attributes["inputmode"] = "decimal" } }

        fieldSet {
            legend { +"Amazon-Zugang (LWA)" }
            check("Demo-Modus (Beispieldaten statt echter Bestellungen)", "demoMode", s.demoMode)
            text("LWA Client-ID (amzn1.application-oa2-client…)", "clientId", s.clientId)
            secret("LWA Client-Secret", "clientSecret", s.clientSecret.isNotEmpty(), "clearClientSecret")
            secret("Refresh-Token (Atzr|…)", "refreshToken", s.refreshToken.isNotEmpty(), "clearRefreshToken")
            text("Händler-ID / Seller ID (für Stornierungen)", "sellerId", s.sellerId,
                "Steht im Seller Central unter Einstellungen → Kontoinformationen → Ihre Händlerkennung (Händler-Token).")
            label {
                +"Region"
                select { name = "region"; Region.entries.forEach { r -> option { value = r.name; selected = r.name == s.region; +r.label } } }
            }
            div("label") { +"Marktplätze" }
            div("checks") {
                Marketplace.distinctById().forEach { m ->
                    label("check") { checkBoxInput(name = "marketplace") { value = m.id; checked = m.id in s.marketplaceIds }; +" ${m.label}" }
                }
            }
            number("Bestellungen der letzten … Tage (1–90)", "daysBack", s.daysBack.toString())
            check("Nur selbst versendete Bestellungen (FBM)", "onlyMfn", s.onlyMerchantFulfilled)
            check("Auch noch nicht bezahlte Bestellungen (Ausstehend) zeigen", "includePending", s.includePending)
            check("Käufer- und Adressdaten abrufen (Rolle „Direct-to-Consumer Shipping“)", "requestPii", s.requestPii)
            number("Automatisch aktualisieren alle … Minuten (0 = aus)", "autoRefresh", s.autoRefreshMinutes.toString())
        }
        fieldSet {
            legend { +"Käufernachrichten (E-Mail)" }
            p("small") { +"Amazon leitet Käufernachrichten an deine E-Mail-Adresse weiter. Die Website liest sie per IMAP und antwortet per SMTP." }
            check("Postfach abrufen", "mailEnabled", s.mailEnabled)
            details {
                summary { +"Server gängiger Anbieter" }
                ul { MailProvider.entries.filter { it.imapHost.isNotEmpty() }.forEach { li("small") { +("${it.label}: IMAP ${it.imapHost}, SMTP ${it.smtpHost}:${it.smtpPort}" + if (it.hint.isNotEmpty()) " – ${it.hint}" else "") } } }
            }
            text("IMAP-Server", "imapHost", s.imapHost)
            number("IMAP-Port", "imapPort", s.imapPort.toString())
            text("SMTP-Server", "smtpHost", s.smtpHost)
            number("SMTP-Port (465 = SSL, 587 = STARTTLS)", "smtpPort", s.smtpPort.toString())
            text("E-Mail-Adresse / Benutzername", "mailUser", s.mailUser)
            secret("Passwort (bei Gmail ein App-Passwort)", "mailPassword", s.mailPassword.isNotEmpty(), "clearMailPassword")
            text("Absenderadresse für Antworten (leer = wie oben)", "mailFrom", s.mailFrom)
            text("Ordner (Standard: INBOX)", "mailFolder", s.mailFolder)
            number("Nachrichten der letzten … Tage", "mailDaysBack", s.mailDaysBack.toString())
        }
        fieldSet {
            legend { +"Plentymarkets" }
            text("System-URL (z. B. https://p12345.my.plentysystems.com)", "plentyUrl", s.plentyUrl)
            text("Benutzername (REST-API-Benutzer)", "plentyUser", s.plentyUser)
            secret("Passwort", "plentyPassword", s.plentyPassword.isNotEmpty(), "clearPlentyPassword")
            div("grid") {
                number("Status Storniert", "plentyCancel", formatStatus(s.plentyCancelStatus))
                number("Adresse prüfen bei", "plentyCheck", formatStatus(s.plentyCheckStatus))
                number("Status nach Adresskorrektur", "plentyRelease", formatStatus(s.plentyReleaseStatus))
                number("Warenausgang gebucht", "plentyShipped", formatStatus(s.plentyShippedStatus))
                number("Mit Geschenkkarte", "plentyGift", formatStatus(s.plentyGiftStatus))
            }
        }
        button(classes = "primary") { +"Speichern & laden" }
    }
}

fun HTML.usersPage(ctx: Ctx, users: List<User>) = page(ctx, "Benutzer", "users") {
    h1 { +"Benutzer" }
    p("muted") {
        +("Administratoren dürfen zusätzlich Einstellungen und Benutzer verwalten und das Protokoll sehen. " +
            "Mitarbeiter sehen Bestellungen und Nachrichten und dürfen Aktionen ausführen, sehen aber keine Zugangsdaten.")
    }
    table("list") {
        thead { tr { th { +"Benutzer" }; th { +"Rolle" }; th { +"Status" }; th { +"Letzte Anmeldung" }; th { +"Aktionen" } } }
        tbody {
            users.forEach { u ->
                tr {
                    td { strong { +u.username }; if (u.displayName.isNotBlank()) div("small") { +u.displayName } }
                    td { +u.role.label }
                    td {
                        when {
                            !u.active -> badge("Deaktiviert", "gray")
                            u.lockedUntilEpochMs > System.currentTimeMillis() -> badge("Gesperrt (Fehlversuche)", "orange")
                            u.mustChangePassword -> badge("Startpasswort", "amber")
                            else -> badge("Aktiv", "green")
                        }
                    }
                    td { +formatTime(u.lastLoginEpochMs) }
                    td("actions") {
                        val base = "/benutzer/${enc(u.id)}"
                        postForm(ctx, "$base/passwort", "Neues Startpasswort für ${u.username} erzeugen? Das alte Passwort gilt dann nicht mehr.", "inline") { button { +"Passwort zurücksetzen" } }
                        if (u.id != ctx.user.id) {
                            postForm(ctx, "$base/rolle", "Rolle von ${u.username} ändern?", "inline") { button { +(if (u.isAdmin) "Zu Mitarbeiter" else "Zu Admin") } }
                            if (u.active) postForm(ctx, "$base/sperren", "${u.username} deaktivieren?", "inline") { button { +"Deaktivieren" } }
                            else postForm(ctx, "$base/entsperren", classes = "inline") { button { +"Aktivieren" } }
                            postForm(ctx, "$base/loeschen", "${u.username} endgültig löschen?", "inline") { button(classes = "danger") { +"Löschen" } }
                        } else if (u.lockedUntilEpochMs > System.currentTimeMillis()) {
                            postForm(ctx, "$base/entsperren", classes = "inline") { button { +"Entsperren" } }
                        }
                    }
                }
            }
        }
    }
    section {
        h2 { +"Neuen Benutzer anlegen" }
        postForm(ctx, "/benutzer/neu", classes = "narrow") {
            label { +"Benutzername"; textInput(name = "username") { required = true; attributes["autocomplete"] = "off" } }
            label { +"Name (optional)"; textInput(name = "displayName") }
            label { +"Rolle"; select { name = "role"; option { value = "STAFF"; +"Mitarbeiter" }; option { value = "ADMIN"; +"Administrator" } } }
            label {
                +"Startpasswort (leer = automatisch erzeugen)"
                passwordInput(name = "password") { attributes["autocomplete"] = "new-password" }
                small { +"Muss bei der ersten Anmeldung geändert werden." }
            }
            button(classes = "primary") { +"Anlegen" }
        }
    }
}

fun HTML.auditPage(ctx: Ctx, entries: List<AuditEntry>) = page(ctx, "Protokoll", "audit") {
    h1 { +"Protokoll" }
    p("muted") { +"Die letzten ${entries.size} Einträge: Anmeldungen, Stornierungen, Adresskorrekturen, Aufteilungen, Antworten und Änderungen an Einstellungen und Benutzern." }
    table("list") {
        thead { tr { th { +"Zeit" }; th { +"Benutzer" }; th { +"Aktion" }; th { +"Details" } } }
        tbody { entries.forEach { e -> tr { td { +formatTime(e.atEpochMs) }; td { +e.user }; td { +e.action }; td { +e.detail } } } }
    }
}
