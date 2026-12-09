package com.sellerorders.web

import com.sellerorders.app.api.Region
import com.sellerorders.app.plenty.PlentyAddress
import com.sellerorders.app.plenty.PlentyAddressOption
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import java.net.URLEncoder

fun enc(s: String): String = URLEncoder.encode(s, Charsets.UTF_8)
fun orderUrl(id: String) = "/bestellung/${enc(id)}"

fun Application.routes(service: AppService, config: WebConfig) {
    routing {
        staticResources("/static", "static")

        get("/health") { call.respondText("ok", ContentType.Text.Plain) }

        // ---------------- Anmeldung ----------------
        get("/anmelden") {
            if (call.sessions.get<WebSession>()?.let { service.users.byId(it.userId) } != null) {
                return@get call.respondRedirect("/")
            }
            call.respondHtml { loginPage(null) }
        }
        rateLimit(LOGIN_LIMIT) {
            post("/anmelden") {
                val p = call.receiveParameters()
                val result = service.users.login(p["username"].orEmpty(), p["password"].orEmpty())
                val user = result.user
                if (user == null) {
                    service.audit.log(p["username"].orEmpty().take(50), "Anmeldung fehlgeschlagen")
                    call.respondHtml(HttpStatusCode.Unauthorized) { loginPage(result.error) }
                    return@post
                }
                val now = System.currentTimeMillis()
                call.sessions.set(WebSession(user.id, user.sessionVersion, Passwords.random(32), now, now))
                service.audit.log(user.username, "Angemeldet")
                call.respondRedirect(if (user.mustChangePassword) "/konto" else "/")
            }
        }
        post("/abmelden") {
            call.sessions.clear<WebSession>()
            call.respondRedirect("/anmelden")
        }

        // ---------------- Bestellungen ----------------
        get("/") {
            val ctx = call.ctx(service) ?: return@get
            val v = service.view()
            if (!v.isConfigured && ctx.user.isAdmin) {
                call.respondRedirect("/einstellungen"); return@get
            }
            val q = call.request.queryParameters
            call.respondHtml { ordersPage(ctx, v, q["f"], q["q"].orEmpty(), q["alle"] == "1") }
        }
        post("/aktualisieren") {
            val ctx = call.ctx(service) ?: return@post
            call.form(ctx, "/") ?: return@post
            if (!service.startRefresh()) call.flash("Die Aktualisierung läuft bereits.")
            call.respondRedirect(call.request.headers["Referer"]?.let(::sameOriginPath) ?: "/")
        }
        get("/status") {
            // Für die automatische Aktualisierung der Seite, solange ein Abruf läuft.
            call.ctx(service) ?: return@get
            val v = service.view()
            call.respondText("""{"refreshing":${v.refreshing},"fetchedAt":${v.fetchedAtEpochMs ?: 0}}""", ContentType.Application.Json)
        }

        get("/bestellung/{id}") {
            val ctx = call.ctx(service) ?: return@get
            val id = call.parameters["id"].orEmpty()
            val (order, error) = service.order(id)
            call.respondHtml { orderPage(ctx, service.view(), id, order, error, service.repo) }
        }
        post("/bestellung/{id}/plenty") {
            val ctx = call.ctx(service) ?: return@post
            val id = call.parameters["id"].orEmpty()
            call.form(ctx, orderUrl(id)) ?: return@post
            action(call, service, orderUrl(id), "Status in Plentymarkets abgefragt.") { service.repo.lookupPlenty(id) }
        }
        post("/bestellung/{id}/storno") {
            val ctx = call.ctx(service) ?: return@post
            val id = call.parameters["id"].orEmpty()
            call.form(ctx, orderUrl(id)) ?: return@post
            val order = service.order(id).first
            if (order == null) {
                call.flash("Bestellung nicht gefunden.", true); call.respondRedirect(orderUrl(id)); return@post
            }
            action(call, service, orderUrl(id), "Stornierung ausgeführt – Ergebnis siehe unten.") {
                val state = service.repo.acceptCancellation(order)
                val r = state.cancellations[id]
                service.audit.log(ctx.user.username, "Stornierung angenommen", "$id · Plenty: " +
                    (if (r?.plentyStatusSet == true) "Status gesetzt" else r?.plentyError ?: "–") +
                    " · Amazon: " + (r?.amazonFeedId?.let { "Feed $it" } ?: r?.amazonError ?: "–"))
                state
            }
        }
        post("/bestellung/{id}/storno-status") {
            val ctx = call.ctx(service) ?: return@post
            val id = call.parameters["id"].orEmpty()
            call.form(ctx, orderUrl(id)) ?: return@post
            action(call, service, orderUrl(id), "Stand bei Amazon abgefragt.") { service.repo.refreshCancelFeed(id) }
        }
        post("/bestellung/{id}/adresse") {
            val ctx = call.ctx(service) ?: return@post
            val id = call.parameters["id"].orEmpty()
            val p = call.form(ctx, orderUrl(id)) ?: return@post
            val plentyOrder = service.view().plentyFor(id)
            val original = plentyOrder?.deliveryAddress
            if (plentyOrder == null || original == null) {
                call.flash("Plenty-Auftrag oder Lieferadresse nicht gefunden – bitte Status neu abfragen.", true)
                call.respondRedirect(orderUrl(id)); return@post
            }
            val edited = addressFromForm(original, p)
            action(call, service, orderUrl(id), "Adresse in Plentymarkets geändert und Status gesetzt.") {
                val s = service.repo.acceptAddressFix(id, plentyOrder, edited)
                service.audit.log(ctx.user.username, "Adresse korrigiert", "$id (Plenty ${plentyOrder.id})")
                s
            }
        }
        post("/bestellung/{id}/aufteilen") {
            val ctx = call.ctx(service) ?: return@post
            val id = call.parameters["id"].orEmpty()
            call.form(ctx, orderUrl(id)) ?: return@post
            val plentyOrder = service.view().plentyFor(id)
            if (plentyOrder == null) {
                call.flash("Plenty-Auftrag nicht gefunden.", true); call.respondRedirect(orderUrl(id)); return@post
            }
            action(call, service, orderUrl(id), "Lieferaufträge in Plentymarkets angelegt.") {
                val s = service.repo.splitIntoDeliveryOrders(id, plentyOrder)
                service.audit.log(ctx.user.username, "In Lieferaufträge aufgeteilt", "$id (Plenty ${plentyOrder.id})")
                s
            }
        }

        // ---------------- Nachrichten ----------------
        get("/nachrichten") {
            val ctx = call.ctx(service) ?: return@get
            call.respondHtml { messagesPage(ctx, service.view()) }
        }
        get("/nachricht") {
            val ctx = call.ctx(service) ?: return@get
            call.respondHtml { messagePage(ctx, service.view(), call.request.queryParameters["id"].orEmpty()) }
        }
        post("/nachricht/antworten") {
            val ctx = call.ctx(service) ?: return@post
            val p = call.receiveFormOrNull(ctx, "/nachrichten") ?: return@post
            val id = p["id"].orEmpty()
            val back = "/nachricht?id=${enc(id)}"
            val text = p["text"].orEmpty().trim()
            val message = service.view().messages.messages.firstOrNull { it.messageId == id }
            when {
                message == null -> call.flash("Nachricht nicht gefunden.", true)
                text.isEmpty() -> call.flash("Bitte einen Antworttext eingeben.", true)
                else -> try {
                    service.exclusive { service.repo.sendReply(message, text) }
                    service.audit.log(ctx.user.username, "Antwort an Käufer gesendet", message.orderId ?: message.subject)
                    call.flash("Antwort gesendet.")
                } catch (e: Exception) {
                    call.flash(e.message ?: e.javaClass.simpleName, true)
                }
            }
            call.respondRedirect(back)
        }

        // ---------------- Artikel ----------------
        get("/artikel") {
            val ctx = call.ctx(service) ?: return@get
            val q = call.request.queryParameters
            call.respondHtml { articlesPage(ctx, service.view(), q["q"].orEmpty(), q["ohne"] == "1") }
        }
        post("/artikel/aktualisieren") {
            val ctx = call.ctx(service) ?: return@post
            call.form(ctx, "/artikel") ?: return@post
            try {
                val a = service.exclusive { service.repo.refreshArticles() }
                call.flash("${a.articles.size} Artikel geladen.")
            } catch (e: Exception) {
                call.flash(e.message ?: e.javaClass.simpleName, true)
            }
            call.respondRedirect("/artikel")
        }
        post("/artikel/paketgroesse") {
            val ctx = call.ctx(service) ?: return@post
            val p = call.form(ctx, "/artikel") ?: return@post
            val variation = p["variationId"]?.toIntOrNull()
            val max = p["max"]?.trim()?.takeIf { it.isNotEmpty() }?.toIntOrNull()
            if (variation != null) {
                service.exclusive { service.repo.setMaxPerPackage(variation, max) }
            }
            call.respondRedirect(sameOriginPath(p["back"].orEmpty()) ?: "/artikel")
        }

        // ---------------- Konto ----------------
        get("/konto") {
            val ctx = call.ctx(service) ?: return@get
            call.respondHtml { accountPage(ctx) }
        }
        post("/konto") {
            val ctx = call.ctx(service) ?: return@post
            val p = call.form(ctx, "/konto") ?: return@post
            val current = p["current"].orEmpty()
            val new = p["new"].orEmpty()
            val error = when {
                !Passwords.verify(current, ctx.user.passwordHash) -> "Das aktuelle Passwort stimmt nicht."
                new != p["repeat"] -> "Die beiden neuen Passwörter stimmen nicht überein."
                new == current -> "Das neue Passwort muss sich vom alten unterscheiden."
                else -> Passwords.problem(new)
            }
            if (error != null) {
                call.flash(error, true); call.respondRedirect("/konto"); return@post
            }
            val updated = service.users.setPassword(ctx.user, new, mustChange = false)
            service.audit.log(ctx.user.username, "Eigenes Passwort geändert")
            // Diese Sitzung bleibt angemeldet, alle anderen werden abgemeldet.
            call.sessions.set(ctx.session.copy(version = updated.sessionVersion, flash = "Passwort geändert.", flashError = false))
            call.respondRedirect("/")
        }

        // ---------------- Verwaltung (nur Admin) ----------------
        get("/einstellungen") {
            val ctx = call.ctx(service, admin = true) ?: return@get
            call.respondHtml { settingsPage(ctx, service.settingsStore.stored()) }
        }
        post("/einstellungen") {
            val ctx = call.ctx(service, admin = true) ?: return@post
            val p = call.form(ctx, "/einstellungen") ?: return@post
            val old = service.settingsStore.stored()
            val new = settingsFromForm(old, p)
            service.exclusive {
                service.repo.saveSettings(new.toAppSettings())
                service.settingsStore.saveStored(new)
            }
            service.clearDetails()
            service.audit.log(ctx.user.username, "Einstellungen geändert")
            val configured = new.demoMode || new.toAppSettings().api.isComplete
            if (configured) service.startRefresh()
            call.flash(if (configured) "Gespeichert. Daten werden geladen …" else
                "Gespeichert. Für Amazon fehlen noch Client-ID, Client-Secret, Refresh-Token oder Marktplatz.")
            call.respondRedirect(if (configured) "/" else "/einstellungen")
        }

        get("/benutzer") {
            val ctx = call.ctx(service, admin = true) ?: return@get
            call.respondHtml { usersPage(ctx, service.users.all()) }
        }
        post("/benutzer/neu") {
            val ctx = call.ctx(service, admin = true) ?: return@post
            val p = call.form(ctx, "/benutzer") ?: return@post
            val given = p["password"].orEmpty()
            val pw = given.ifBlank { Passwords.random(14) }
            try {
                val u = service.users.create(p["username"].orEmpty(), p["displayName"].orEmpty(),
                    if (p["role"] == "ADMIN") Role.ADMIN else Role.STAFF, pw, mustChange = true)
                service.audit.log(ctx.user.username, "Benutzer angelegt", "${u.username} (${u.role.label})")
                call.flash("Benutzer „${u.username}“ angelegt." +
                    if (given.isBlank()) " Startpasswort: $pw  (wird nur jetzt angezeigt; muss bei der ersten Anmeldung geändert werden)" else
                        " Das Passwort muss bei der ersten Anmeldung geändert werden.")
            } catch (e: IllegalArgumentException) {
                call.flash(e.message ?: "Ungültige Eingabe", true)
            }
            call.respondRedirect("/benutzer")
        }
        post("/benutzer/{id}/{aktion}") {
            val ctx = call.ctx(service, admin = true) ?: return@post
            call.form(ctx, "/benutzer") ?: return@post
            val target = service.users.byId(call.parameters["id"].orEmpty())
            val aktion = call.parameters["aktion"]
            if (target == null) {
                call.flash("Benutzer nicht gefunden.", true); call.respondRedirect("/benutzer"); return@post
            }
            val lastAdmin = target.isAdmin && target.active && service.users.activeAdminCount() <= 1
            val self = target.id == ctx.user.id
            when (aktion) {
                "passwort" -> {
                    val pw = Passwords.random(14)
                    service.users.setPassword(target, pw, mustChange = true)
                    service.audit.log(ctx.user.username, "Passwort zurückgesetzt", target.username)
                    call.flash("Neues Startpasswort für „${target.username}“: $pw  (wird nur jetzt angezeigt)")
                }
                "sperren" -> if (self || lastAdmin) call.flash("Du kannst dich bzw. den letzten Administrator nicht deaktivieren.", true) else {
                    service.users.replace(target.copy(active = false, sessionVersion = target.sessionVersion + 1))
                    service.audit.log(ctx.user.username, "Benutzer deaktiviert", target.username)
                    call.flash("„${target.username}“ ist deaktiviert und wurde abgemeldet.")
                }
                "entsperren" -> {
                    service.users.replace(target.copy(active = true, failedLogins = 0, lockedUntilEpochMs = 0))
                    service.audit.log(ctx.user.username, "Benutzer aktiviert", target.username)
                    call.flash("„${target.username}“ ist wieder aktiv.")
                }
                "rolle" -> if (lastAdmin || self) call.flash("Die eigene Rolle bzw. die des letzten Administrators lässt sich nicht ändern.", true) else {
                    val role = if (target.isAdmin) Role.STAFF else Role.ADMIN
                    service.users.replace(target.copy(role = role))
                    service.audit.log(ctx.user.username, "Rolle geändert", "${target.username} → ${role.label}")
                    call.flash("„${target.username}“ ist jetzt ${role.label}.")
                }
                "loeschen" -> if (self || lastAdmin) call.flash("Du kannst dich bzw. den letzten Administrator nicht löschen.", true) else {
                    service.users.delete(target.id)
                    service.audit.log(ctx.user.username, "Benutzer gelöscht", target.username)
                    call.flash("„${target.username}“ gelöscht.")
                }
                else -> call.flash("Unbekannte Aktion.", true)
            }
            call.respondRedirect("/benutzer")
        }
        get("/protokoll") {
            val ctx = call.ctx(service, admin = true) ?: return@get
            call.respondHtml { auditPage(ctx, service.audit.recent()) }
        }
    }
}

private suspend fun ApplicationCall.receiveFormOrNull(ctx: Ctx, back: String): Parameters? = form(ctx, back)

/** Führt eine Plenty/Amazon-Aktion exklusiv aus und meldet Erfolg oder Fehler. */
private suspend fun action(call: ApplicationCall, service: AppService, back: String, done: String, block: suspend () -> Any?) {
    try {
        service.exclusive { block() }
        call.flash(done)
    } catch (e: Exception) {
        call.flash(e.message ?: e.javaClass.simpleName, true)
    }
    call.respondRedirect(back)
}

/** Nur Pfade dieser Website als Rücksprungziel zulassen. */
fun sameOriginPath(url: String): String? {
    val path = runCatching { java.net.URI(url) }.getOrNull()?.let { u ->
        (u.rawPath ?: "") + (u.rawQuery?.let { "?$it" } ?: "")
    } ?: return null
    return path.takeIf { it.startsWith("/") && !it.startsWith("//") }
}

private fun addressFromForm(original: PlentyAddress, p: Parameters): PlentyAddress {
    fun f(name: String) = p[name]?.trim().orEmpty()
    var a = original.copy(
        name1 = f("name1"), name2 = f("name2"), name3 = f("name3"),
        address1 = f("address1"), address2 = f("address2"), address3 = f("address3"),
        postalCode = f("postalCode"), town = f("town"),
        isPackstation = f("address1").equals("PACKSTATION", true),
        isPostfiliale = f("address1").equals("POSTFILIALE", true),
    )
    val post = f("postNumber").filter(Char::isDigit)
    if (a.isPackstation == true || a.isPostfiliale == true || post.isNotEmpty()) {
        val id = original.options.firstOrNull { it.typeId == PlentyAddress.OPTION_POST_NUMBER }?.id
        a = a.copy(options = a.options.filter { it.typeId != PlentyAddress.OPTION_POST_NUMBER } +
            PlentyAddressOption(id, PlentyAddress.OPTION_POST_NUMBER, post))
    }
    return a
}

private fun settingsFromForm(old: StoredSettings, p: Parameters): StoredSettings {
    fun s(name: String) = p[name]?.trim().orEmpty()
    fun secret(name: String, current: String) = p[name]?.takeIf { it.isNotBlank() }?.trim() ?: current
    fun int(name: String, def: Int, range: IntRange) = (s(name).toIntOrNull() ?: def).coerceIn(range)
    fun dbl(name: String, def: Double) = s(name).replace(',', '.').toDoubleOrNull() ?: def
    fun bool(name: String) = p[name] == "on"
    return old.copy(
        clientId = s("clientId"),
        clientSecret = if (bool("clearClientSecret")) "" else secret("clientSecret", old.clientSecret),
        refreshToken = if (bool("clearRefreshToken")) "" else secret("refreshToken", old.refreshToken),
        region = s("region").takeIf { r -> Region.entries.any { it.name == r } } ?: "EU",
        marketplaceIds = p.getAll("marketplace").orEmpty().distinct(),
        daysBack = int("daysBack", 30, 1..90),
        onlyMerchantFulfilled = bool("onlyMfn"),
        includePending = bool("includePending"),
        requestPii = bool("requestPii"),
        demoMode = bool("demoMode"),
        sellerId = s("sellerId"),
        mailEnabled = bool("mailEnabled"),
        imapHost = s("imapHost"), imapPort = int("imapPort", 993, 1..65535),
        smtpHost = s("smtpHost"), smtpPort = int("smtpPort", 465, 1..65535),
        mailUser = s("mailUser"),
        mailPassword = if (bool("clearMailPassword")) "" else p["mailPassword"]?.takeIf { it.isNotEmpty() } ?: old.mailPassword,
        mailFrom = s("mailFrom"), mailFolder = s("mailFolder").ifBlank { "INBOX" },
        mailDaysBack = int("mailDaysBack", 30, 1..365),
        plentyUrl = s("plentyUrl"), plentyUser = s("plentyUser"),
        plentyPassword = if (bool("clearPlentyPassword")) "" else p["plentyPassword"]?.takeIf { it.isNotEmpty() } ?: old.plentyPassword,
        plentyCancelStatus = dbl("plentyCancel", 8.0),
        plentyCheckStatus = dbl("plentyCheck", 2.0),
        plentyReleaseStatus = dbl("plentyRelease", 5.0),
        plentyShippedStatus = dbl("plentyShipped", 7.0),
        plentyGiftStatus = dbl("plentyGift", 4.1),
        autoRefreshMinutes = int("autoRefresh", 10, 0..1440),
    )
}

